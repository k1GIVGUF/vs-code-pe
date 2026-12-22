#!/usr/bin/env python3
# 构建内置工具链：从 Termux 仓库解析依赖、下载 .deb、解包到统一前缀，生成供 APK 打包的 tar。
import gzip, os, re, shutil, subprocess, sys, tarfile, concurrent.futures, urllib.request, time, json

# 工具链工作目录：默认使用脚本所在工程上级目录下的 .toolchain-build，可用环境变量 VSCM_TOOLCHAIN_DIR 覆盖。
# 注意：本脚本只用于重新生成离线工具链（需要联网下载 Termux bootstrap / .deb 并用 dpkg-deb、patchelf、tar、gzip）。
# 成品需 gzip 压缩后放入 app/src/main/assets/toolchain.pak（注意不要命名为 .tar.gz：AGP 8 合并资产时会自动解压 .gz 后缀）。
ROOT = os.environ.get('VSCM_TOOLCHAIN_DIR') or os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', '.toolchain-build'))
MIRROR = 'https://mirrors.pku.edu.cn/termux/apt/termux-main'
PREFIX = os.path.join(ROOT, 'prefix')
DEBS = os.path.join(ROOT, 'debs')
BOOT = os.path.join(ROOT, 'boot')

SEEDS = [
    'clang', 'make', 'cmake', 'ninja', 'binutils', 'pkg-config',
    'git', 'ripgrep', 'jq', 'sqlite', 'lua54', 'lua-language-server',
    'python', 'python-pip', 'python-numpy', 'python-pandas', 'python-pillow', 'python-scipy',
    'nodejs', 'npm', 'esbuild',
    'openjdk-21', 'kotlin', 'gradle', 'maven',
    'golang', 'rust', 'rust-analyzer',
    'ruby', 'php',
    'proot', 'bash-completion', 'file', 'which', 'unzip', 'zip', 'wget', 'tree',
]

def parse_packages(text):
    out = []
    for b in text.split('\n\n'):
        d = {}
        for l in b.splitlines():
            if ':' in l:
                k, v = l.split(':', 1)
                d[k] = v.strip()
        if 'Package' in d:
            out.append(d)
    return out

def dep_alts(dep):
    res = []
    for part in dep.split(','):
        part = part.strip()
        if not part:
            continue
        alts = [a.strip().split(' ')[0].split(':')[0] for a in part.split('|') if a.strip()]
        if alts:
            res.append(alts)
    return res

def main():
    os.makedirs(DEBS, exist_ok=True)
    pkgs_list = parse_packages(gzip.open(os.path.join(ROOT, 'Packages.gz'), 'rt', errors='ignore').read())
    pkgs = {p['Package']: p for p in pkgs_list}
    prov = {}
    for n, p in pkgs.items():
        for x in p.get('Provides', '').split(','):
            toks = x.strip().split()
            if toks:
                prov.setdefault(toks[0].split('(')[0], n)
    installed = {}
    for b in open(os.path.join(BOOT, 'var/lib/dpkg/status'), errors='ignore').read().split('\n\n'):
        d = {}
        for l in b.splitlines():
            if ':' in l:
                k, v = l.split(':', 1)
                d[k] = v.strip()
        if d.get('Package') and d.get('Status', '').endswith('installed'):
            installed[d['Package']] = d
    needed = []
    seen = set(installed)
    missing = []
    def go(n):
        if n in seen:
            return
        real = prov.get(n, n)
        if real not in pkgs:
            missing.append(n)
            return
        seen.add(real)
        needed.append(real)
        for alts in dep_alts(pkgs[real].get('Depends', '')):
            pick = None
            for a in alts:
                r = prov.get(a, a)
                if r in pkgs or r in seen:
                    pick = r
                    break
            if pick:
                go(pick)
            else:
                missing.append('/'.join(alts))
    for s in SEEDS:
        go(s)
    print('需要下载', len(needed), '个包；缺失依赖', missing[:5], flush=True)
    urls = []
    for n in needed:
        p = pkgs[n]
        fn = p['Filename']
        out = os.path.join(DEBS, os.path.basename(fn))
        urls.append((n, MIRROR + '/' + fn, out, int(p.get('Size', 0))))
    # 并发下载（带重试与断点续传）
    def fetch(item):
        n, url, out, size = item
        if os.path.exists(out) and os.path.getsize(out) == size:
            return out
        for attempt in range(4):
            try:
                req = urllib.request.Request(url, headers={'User-Agent': 'curl/8.0'})
                with urllib.request.urlopen(req, timeout=60) as r, open(out + '.part', 'wb') as f:
                    shutil.copyfileobj(r, f, 1 << 20)
                if os.path.getsize(out + '.part') != size:
                    raise IOError('size mismatch')
                os.replace(out + '.part', out)
                return out
            except Exception as e:
                print('重试', n, attempt, e, flush=True)
                time.sleep(2)
        raise RuntimeError('下载失败: ' + url)
    t0 = time.time()
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as ex:
        list(ex.map(fetch, urls))
    print('下载完成 %.1fs' % (time.time() - t0), flush=True)

    # 清理旧前缀并重新构建
    if os.path.exists(PREFIX):
        shutil.rmtree(PREFIX)
    os.makedirs(PREFIX)
    subprocess.run(['cp', '-a', BOOT + '/.', PREFIX], check=True)
    # 应用 bootstrap 的符号链接清单（zip 不保留 symlink）
    # 格式：目标←链接路径
    syms = 0
    for line in open(os.path.join(BOOT, 'SYMLINKS.txt'), errors='ignore'):
        line = line.rstrip('\n')
        if '←' not in line:
            continue
        target, link = line.split('←', 1)
        link = link.lstrip('./')
        tp = os.path.join(PREFIX, link)
        os.makedirs(os.path.dirname(tp), exist_ok=True)
        if os.path.lexists(tp):
            os.remove(tp)
        if target.startswith('/data/data/com.termux/files/usr/'):
            tgt_rel = target[len('/data/data/com.termux/files/usr/'):]
            target = os.path.relpath(os.path.join(PREFIX, tgt_rel), os.path.dirname(tp))
        os.symlink(target, tp)
        syms += 1
    print('bootstrap symlinks', syms, flush=True)

    # 解包全部 deb（Termux 的 .deb 内路径是 data/data/com.termux/files/usr/...，
    # 需要先解到临时目录，再把 payload 合并到统一前缀，否则 clang/python/node 等会嵌套在 prefix/data/... 下）
    DEBTMP = os.path.join(ROOT, 'debtmp')
    if os.path.exists(DEBTMP):
        shutil.rmtree(DEBTMP)
    for n, url, out, size in urls:
        shutil.rmtree(DEBTMP, ignore_errors=True)
        os.makedirs(DEBTMP)
        r = subprocess.run(['dpkg-deb', '-x', out, DEBTMP])
        if r.returncode != 0:
            raise RuntimeError('解包失败 ' + n)
        nested = os.path.join(DEBTMP, 'data/data/com.termux/files/usr')
        if not os.path.isdir(nested):
            nested = DEBTMP
        # 合并到 PREFIX（后来解包的包会覆盖 bootstrap 中同名文件，与 Termux 升级语义一致）
        subprocess.run(['cp', '-a', nested + '/.', PREFIX + '/'], check=True)
    shutil.rmtree(DEBTMP, ignore_errors=True)
    print('解包完成', flush=True)

    # 额外兼容命令别名（只新增，不改原文件）
    bindir = os.path.join(PREFIX, 'bin')
    aliases = {
        'cc': 'clang', 'c++': 'clang++', 'python': 'python3', 'pip': 'pip3',
        'node': 'node', 'lua': 'lua54', 'open': 'xdg-open',
    }
    for a, b in aliases.items():
        ap = os.path.join(bindir, a)
        bp = os.path.join(bindir, b)
        if os.path.exists(bp) and not os.path.lexists(ap):
            os.symlink(b, ap)

    # proot 需要在 proot 之外直接运行：把 proot 及其直接依赖的 ELF RUNPATH 改到应用真实前缀
    real_lib = '/data/data/com.vscodemobile/files/usr/lib'
    for rel in ['bin/proot', 'lib/libtalloc.so.2', 'lib/libtalloc.so', 'lib/libandroid-shmem.so', 'lib/libasyncns.so.0']:
        p = os.path.join(PREFIX, rel)
        if os.path.isfile(p) and not os.path.islink(p):
            subprocess.run(['patchelf', '--set-rpath', real_lib, p], check=False)
    # 检查 proot 依赖
    proot = os.path.join(PREFIX, 'bin/proot')
    print('proot exists:', os.path.exists(proot))

    # 清理缓存/文档/大无用目录（保留 license 与必要配置；只清理明显无用缓存）
    for d in ['var/cache/apt', 'var/lib/apt/lists', 'tmp']:
        dp = os.path.join(PREFIX, d)
        if os.path.isdir(dp):
            shutil.rmtree(dp)
            os.makedirs(dp, exist_ok=True)
    # 删除 __pycache__ / .pyc 体积
    for root, dirs, files in os.walk(PREFIX):
        for fn in files:
            if fn.endswith(('.pyc', '.pyo')):
                try: os.remove(os.path.join(root, fn))
                except: pass
    # 确保 Gradle 等脚本可执行
    for root, dirs, files in os.walk(os.path.join(PREFIX, 'bin')):
        for fn in files:
            p = os.path.join(root, fn)
            if not os.path.islink(p):
                os.chmod(p, os.stat(p).st_mode | 0o755)
    # 生成 libexec 内可执行权限（dpkg-deb 已保留，这里保险）
    # 打包为 tar（保留 symlink 与权限）
    tar_path = os.path.join(ROOT, 'toolchain.tar')  # 构建后再 gzip -6 为 toolchain.pak
    print('开始打包 tar ...', flush=True)
    t0 = time.time()
    def norm(ti):
        # 归档内顶层目录为 usr/，应用解压到 files/ 下
        ti.name = 'usr/' + ti.name
        if ti.isdir():
            ti.mode = 0o755
        elif ti.isfile():
            ti.mode = ti.mode | 0o600
        ti.uid = ti.gid = 0
        ti.uname = ti.gname = ''
        return ti
    with tarfile.open(tar_path, 'w', format=tarfile.GNU_FORMAT) as tf:
        for name in sorted(os.listdir(PREFIX)):
            tf.add(os.path.join(PREFIX, name), arcname=name, recursive=True, filter=norm)
    print('tar 完成 %.1fs，大小 %.1f MB' % (time.time() - t0, os.path.getsize(tar_path)/1e6), flush=True)

    # 清单摘要
    summary = {'packages': needed, 'seeds': SEEDS}
    json.dump(summary, open(os.path.join(ROOT, 'toolchain_packages.json'), 'w'), ensure_ascii=False, indent=1)
    print('文件数', sum(len(f) for _,_,f in os.walk(PREFIX)), '目录大小 MB', subprocess.check_output(['du','-sm',PREFIX]).decode().split()[0])

if __name__ == '__main__':
    main()
