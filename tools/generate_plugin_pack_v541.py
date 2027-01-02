#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成 VS Code PE v5.4.1 插件合集：内部 UI 插件（.vscm / zip）与脚本插件包（zip）。"""
import json, os, re, shutil, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT.parent / 'plugin-pack-v5.4.1'
VSCM_DIR = OUT / '单文件插件-vscm'
ZIP_DIR = OUT / 'ZIP插件包'
AUTHOR = 'VS Code PE'
VERSION = '1.0.0'

if OUT.exists():
    shutil.rmtree(OUT)
VSCM_DIR.mkdir(parents=True)
ZIP_DIR.mkdir(parents=True)

COLOR_RE = re.compile(r'^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$')

def safe_filename(name):
    return name.replace('/', '-').replace('\\', '-').replace(':', '-').strip()

def check_color(c, where):
    if not COLOR_RE.match(c):
        raise ValueError(f'{where}: bad color {c}')

def make_plugin(key, name, desc, ui=None, input_=None, tags='', version=VERSION):
    o = {
        'vscmPlugin': '1.0',
        'name': name,
        'version': version,
        'author': AUTHOR,
        'description': desc,
    }
    if tags:
        o['tags'] = tags
    if ui:
        o['ui'] = ui
    if input_:
        o['input'] = input_
    # validation mirroring InternalPluginEngine.validate
    if ui:
        for k in ['editorBg','editorFg','gutterFg','cursor','selection','lineHighlight','statusBg','accent']:
            if k in ui:
                check_color(ui[k], f'{key}.ui.{k}')
        if 'backgroundImage' in ui and not isinstance(ui['backgroundImage'], str):
            raise ValueError(key + ' backgroundImage must be str')
        if 'backgroundImageFit' in ui and ui['backgroundImageFit'] not in ('cover','contain','stretch','center'):
            raise ValueError(key + ' fit')
        if 'backgroundImageScope' in ui and ui['backgroundImageScope'] not in ('editor','all'):
            raise ValueError(key + ' scope')
        for k in ['backgroundImageOpacity','backgroundImageDim']:
            if k in ui and not (isinstance(ui[k], (int, float)) and 0 <= ui[k] <= 1):
                raise ValueError(key + ' ' + k)
        if 'backgroundImageBlur' in ui and not (isinstance(ui['backgroundImageBlur'], (int, float)) and 0 <= ui['backgroundImageBlur'] <= 30):
            raise ValueError(key + ' blur')
        mods = ui.get('modules') or {}
        for mn, m in mods.items():
            for ck in ('bg','fg'):
                if ck in m:
                    check_color(m[ck], f'{key}.modules.{mn}.{ck}')
            for nk in ('width','height','minWidth','maxWidth','minHeight','maxHeight'):
                if nk in m and not (isinstance(m[nk], (int, float)) and m[nk] > 0):
                    raise ValueError(f'{key}.{mn}.{nk}')
            if 'visible' in m and not isinstance(m['visible'], bool):
                raise ValueError(f'{key}.{mn}.visible')
    if input_:
        for rule in input_.get('rules', []):
            if not rule.get('pattern'):
                raise ValueError(key + ' empty rule')
            if rule.get('mode', 'literal') == 'regex':
                re.compile(rule['pattern'])
    return o

plugins = []

def add(key, name, desc, ui=None, input_=None, tags=''):
    o = make_plugin(key, name, desc, ui, input_, tags)
    plugins.append((key, name, desc, tags, o))

# ---------- 背景图 ----------
add('bg_editor', '自定义背景图',
    '选择本地图片作为编辑器背景，可调透明度、压暗、模糊、填充方式与作用范围',
    {
        'backgroundImage': '@pick',
        'backgroundImageOpacity': 0.85,
        'backgroundImageDim': 0.18,
        'backgroundImageBlur': 0,
        'backgroundImageFit': 'cover',
        'backgroundImageScope': 'editor',
        'editorBg': '#731E1E1E',
        'editorFg': '#FFF2F2F2',
        'gutterFg': '#CC858585',
        'cursor': '#FF7FE7FF',
        'selection': '#55264F78',
        'lineHighlight': '#22FFFFFF',
        'accent': '#FF4FC1FF'
    }, None, '背景图,图片,自定义,编辑器')
add('bg_all', '自定义背景图 · 全屏',
    '选择本地图片作为整个界面的背景，各面板半透明透出背景图，可调压暗与模糊',
    {
        'backgroundImage': '@pick',
        'backgroundImageOpacity': 1.0,
        'backgroundImageDim': 0.5,
        'backgroundImageBlur': 6,
        'backgroundImageFit': 'cover',
        'backgroundImageScope': 'all',
        'editorBg': '#661E1E1E',
        'editorFg': '#FFF5F5F5',
        'gutterFg': '#CCB8B8B8',
        'cursor': '#FF7FE7FF',
        'selection': '#55264F78',
        'lineHighlight': '#22FFFFFF',
        'accent': '#FF4FC1FF',
        'modules': {
            'titleBar': {'bg': '#CC202124', 'fg': '#FFF2F2F2'},
            'activityBar': {'bg': '#B3262A2E', 'fg': '#FFF0F0F0'},
            'fileDock': {'bg': '#B3262A2E', 'fg': '#FFF0F0F0'},
            'tabBar': {'bg': '#CC202124', 'fg': '#FFF2F2F2'},
            'breadcrumb': {'bg': '#801B1E22', 'fg': '#FFB8C4D0'},
            'editor': {'bg': '#661E1E1E', 'fg': '#FFF5F5F5'},
            'symbolBar': {'bg': '#CC202124', 'fg': '#FFF0F0F0'},
            'statusBar': {'bg': '#CC0E639C', 'fg': '#FFFFFFFF'},
            'sidebar': {'bg': '#B3262A2E', 'fg': '#FFF0F0F0'},
            'terminal': {'bg': '#CC14171A'}
        }
    }, None, '背景图,图片,全屏,磨砂')

# ---------- 液态玻璃系列 ----------
def glass_ui(light=False, blur=18, dim=0.5, panel='#99FFFFFF', editor='#59FFFFFF',
             fg='#FF0B1220', sub='#FF475569', accent='#FF2563EB', cursor='#FF0066FF',
             selection='#330075FF', line='#14FFFFFF', status_bg='#990369A1', status_fg='#FFFFFFFF'):
    ui = {
        'backgroundImage': '@pick',
        'backgroundImageOpacity': 0.95,
        'backgroundImageDim': dim,
        'backgroundImageBlur': blur,
        'backgroundImageFit': 'cover',
        'backgroundImageScope': 'all',
        'editorBg': editor,
        'editorFg': fg,
        'gutterFg': sub,
        'cursor': cursor,
        'selection': selection,
        'lineHighlight': line,
        'accent': accent,
        'modules': {
            'titleBar': {'bg': panel, 'fg': fg},
            'activityBar': {'bg': panel, 'fg': fg},
            'fileDock': {'bg': panel, 'fg': fg},
            'tabBar': {'bg': panel, 'fg': fg},
            'breadcrumb': {'bg': editor, 'fg': sub},
            'editor': {'bg': editor, 'fg': fg},
            'symbolBar': {'bg': panel, 'fg': fg},
            'statusBar': {'bg': status_bg, 'fg': status_fg},
            'sidebar': {'bg': panel, 'fg': fg},
            'terminal': {'bg': panel}
        }
    }
    return ui

add('glass_light', '液态玻璃 · 亮色',
    'Android 12+ 背景图模糊磨砂，白色半透明玻璃面板与深色文字；启用后选择一张图片即可',
    glass_ui(light=True, blur=18, dim=0.45, panel='#99FFFFFF', editor='#59FFFFFF',
             fg='#FF0B1220', sub='#FF475569', accent='#FF2563EB', cursor='#FF0066FF',
             selection='#330075FF', line='#14FFFFFF', status_bg='#99FFFFFF', status_fg='#FF0B1220'),
    None, '液态玻璃,磨砂,亮色,背景图,主题')
add('glass_night', '液态玻璃 · 暗夜',
    '深色半透明磨砂玻璃面板，白色文字与冷色高亮，适合夜间和深色壁纸',
    glass_ui(blur=20, dim=0.55, panel='#99111827', editor='#4D0B1020',
             fg='#FFF8FAFC', sub='#FF94A3B8', accent='#FF38BDF8', cursor='#FF38BDF8',
             selection='#5538BDF8', line='#14FFFFFF', status_bg='#99111827', status_fg='#FFF8FAFC'),
    None, '液态玻璃,磨砂,暗色,背景图,主题')
add('glass_aurora', '液态玻璃 · 极光',
    '青绿与蓝紫氛围的暗色磨砂玻璃，配亮绿高亮，像极光透过玻璃',
    glass_ui(blur=20, dim=0.5, panel='#99101C2E', editor='#40081C2C',
             fg='#FFF0FDF4', sub='#FF99F6E4', accent='#FF34D399', cursor='#FF34D399',
             selection='#5534D399', line='#1AFFFFFF', status_bg='#99101C2E', status_fg='#FFF0FDF4'),
    None, '液态玻璃,磨砂,极光,绿色,背景图,主题')
add('glass_sakura', '液态玻璃 · 樱花',
    '粉色半透明磨砂玻璃面板与深色文字，柔和樱粉高亮',
    glass_ui(blur=18, dim=0.45, panel='#99FFF1F6', editor='#66FFF1F6',
             fg='#FF3B0A1E', sub='#FF9D5B73', accent='#FFDB2777', cursor='#FFDB2777',
             selection='#33DB2777', line='#14DB2777', status_bg='#B3F9A8D4', status_fg='#FF3B0A1E'),
    None, '液态玻璃,磨砂,樱花,粉色,背景图,主题')
add('glass_ocean', '液态玻璃 · 海洋',
    '深海蓝半透明磨砂玻璃，天蓝高亮与白色文字，通透清爽',
    glass_ui(blur=20, dim=0.5, panel='#99102A43', editor='#4D0C2236',
             fg='#FFF0F9FF', sub='#FF93C5FD', accent='#FF38BDF8', cursor='#FF38BDF8',
             selection='#5538BDF8', line='#1AFFFFFF', status_bg='#99102A43', status_fg='#FFF0F9FF'),
    None, '液态玻璃,磨砂,海洋,蓝色,背景图,主题')
add('glass_cyber', '液态玻璃 · 赛博',
    '暗紫外壳、粉紫与青色霓虹高亮的磨砂玻璃主题',
    glass_ui(blur=20, dim=0.55, panel='#99170A2E', editor='#4D120624',
             fg='#FFF5F3FF', sub='#FFC4B5FD', accent='#FFF472B6', cursor='#FF22D3EE',
             selection='#5522D3EE', line='#1AF472B6', status_bg='#99170A2E', status_fg='#FFF5F3FF'),
    None, '液态玻璃,磨砂,赛博,霓虹,暗色,背景图,主题')
add('glass_amber', '液态玻璃 · 琥珀',
    '暖棕半透明磨砂玻璃与琥珀色高亮，适合暖色壁纸',
    glass_ui(blur=18, dim=0.5, panel='#99261A0E', editor='#4D1F140A',
             fg='#FFFFF7ED', sub='#FFD6B896', accent='#FFFB923C', cursor='#FFFB923C',
             selection='#55FB923C', line='#1AFFFFFF', status_bg='#99261A0E', status_fg='#FFFFF7ED'),
    None, '液态玻璃,磨砂,琥珀,暖色,背景图,主题')

# ---------- 主题系列 ----------
def theme_ui(editor_bg, editor_fg, accent, status_bg, status_fg, gutter, cursor, selection,
             line, title_bg, title_fg, activity_bg, activity_fg, dock_bg, dock_fg,
             tab_bg, tab_fg, crumb_bg, crumb_fg, sym_bg, sym_fg, side_bg, side_fg,
             term_bg, extra=None):
    ui = {
        'editorBg': editor_bg, 'editorFg': editor_fg, 'gutterFg': gutter, 'cursor': cursor,
        'selection': selection, 'lineHighlight': line, 'statusBg': status_bg, 'statusFg': status_fg,
        'accent': accent,
        'modules': {
            'titleBar': {'bg': title_bg, 'fg': title_fg},
            'activityBar': {'bg': activity_bg, 'fg': activity_fg},
            'fileDock': {'bg': dock_bg, 'fg': dock_fg},
            'tabBar': {'bg': tab_bg, 'fg': tab_fg},
            'breadcrumb': {'bg': crumb_bg, 'fg': crumb_fg},
            'editor': {'bg': editor_bg, 'fg': editor_fg},
            'symbolBar': {'bg': sym_bg, 'fg': sym_fg},
            'statusBar': {'bg': status_bg, 'fg': status_fg},
            'sidebar': {'bg': side_bg, 'fg': side_fg},
            'terminal': {'bg': term_bg}
        }
    }
    if extra:
        ui.update(extra)
    return ui

add('oled_black', 'OLED 纯黑',
    '纯黑编辑器与面板配色，减少 OLED 屏幕耗电，保留高对比度文字',
    theme_ui('#FF000000','#FFE8E8E8','#FF3B82F6','#FF0B0B0B','#FFD4D4D4','#FF6B7280','#FF60A5FA',
             '#553B82F6','#1400A2FF','#FF0A0A0A','#FFE8E8E8','#FF080808','#FFE8E8E8',
             '#FF080808','#FFE8E8E8','#FF0F0F0F','#FFE8E8E8','#FF0A0A0A','#FF9CA3AF',
             '#FF0A0A0A','#FFE8E8E8','#FF080808','#FFE8E8E8','#FF050505'),
    None, '主题,OLED,纯黑,省电,暗色')

add('green_eye', '墨绿护眼',
    '墨绿色编辑器背景与柔和浅绿文字，长时间编码更护眼',
    theme_ui('#FF10231C','#FFD8E8DF','#FF46C28D','#FF173E33','#FFD8E8DF','#FF6F9A86','#FF7DF3C1',
             '#5534D399','#1A34D399','#FF143027','#FFD8E8DF','#FF0F211A','#FFB7D5C6',
             '#FF0F211A','#FFB7D5C6','#FF16332A','#FFD8E8DF','#FF143027','#FF9CC7B5',
             '#FF0F211A','#FFB7D5C6','#FF0B1A15','#FFD8E8DF','#FF0A1813'),
    None, '主题,墨绿,护眼,绿色,暗色')

add('warm_paper', '暖阳米白',
    '暖米白纸张质感浅色主题，深棕文字与琥珀色高亮',
    theme_ui('#FFF7F1E3','#FF3B3026','#FFB45309','#FFB45309','#FFFFFFFF','#FF8A7A68','#FFB45309',
             '#55F59E0B','#18B45309','#FFEADFC8','#FF3B3026','#FFF1E8D5','#FF3B3026',
             '#FFF1E8D5','#FF3B3026','#FFE8DCC4','#FF3B3026','#FFF7F1E3','#FF7A6A58',
             '#FFEADFC8','#FF3B3026','#FFF1E8D5','#FF3B3026','#FF231D17'),
    None, '主题,米白,暖色,浅色,护眼')

add('sakura_pink', '樱花粉白',
    '浅粉白主题，玫红高亮，适合喜欢明亮柔和界面的人',
    theme_ui('#FFFFF5F8','#FF3F1D2B','#FFDB2777','#FFDB2777','#FFFFFFFF','#FFB07A8E','#FFDB2777',
             '#33DB2777','#14DB2777','#FFFFE4EF','#FF3F1D2B','#FFFFEDF4','#FF3F1D2B',
             '#FFFFEDF4','#FF3F1D2B','#FFFFE8F1','#FF3F1D2B','#FFFFF5F8','#FFA36B82',
             '#FFFFE4EF','#FF3F1D2B','#FFFFEDF4','#FF3F1D2B','#FF2A1620'),
    None, '主题,樱花,粉色,浅色')

add('cyber_neon', '赛博霓虹',
    '深黑紫底色 + 粉青霓虹高亮，低亮度面板与高对比文字',
    theme_ui('#FF0A0A12','#FFE6E6FF','#FF00F5FF','#FF2A0A3A','#FFFFE4FF','#FF7A7AA8','#FF00F5FF',
             '#443B82F6','#1A00F5FF','#FF121222','#FFE6E6FF','#FF0D0D1A','#FFB8B8FF',
             '#FF0D0D1A','#FFB8B8FF','#FF151528','#FFE6E6FF','#FF1B1B33','#FF9F9FFF',
             '#FF121222','#FFE6E6FF','#FF0D0D1A','#FFB8B8FF','#FF080812'),
    None, '主题,赛博,霓虹,暗色,紫色')

add('forest_green', '森系青绿',
    '深森林绿与薄荷青高亮，低饱和暗色主题',
    theme_ui('#FF0F1F1B','#FFE0F2EA','#FF34D399','#FF1B4A3D','#FFE0F2EA','#FF79A99A','#FF6EE7B7',
             '#5534D399','#1A34D399','#FF16322A','#FFE0F2EA','#FF10261F','#FFC3DDD3',
             '#FF10261F','#FFC3DDD3','#FF1A3A31','#FFE0F2EA','#FF16322A','#FFA9CFC0',
             '#FF10261F','#FFC3DDD3','#FF0A1613','#FFE0F2EA','#FF08110F'),
    None, '主题,森系,青绿,暗色')

add('sunset_amber', '日落琥珀',
    '深棕底色与日落橙高亮，温暖低亮度的暗色主题',
    theme_ui('#FF1B120A','#FFFFF3E0','#FFFB923C','#FF5A2E12','#FFFFF3E0','#FFB89778','#FFFDBA74',
             '#55FB923C','#1AFB923C','#FF26180D','#FFFFF3E0','#FF1F140B','#FFE8D5C0',
             '#FF1F140B','#FFE8D5C0','#FF2C1C10','#FFFFF3E0','#FF26180D','#FFD7B99A',
             '#FF1F140B','#FFE8D5C0','#FF120C07','#FFFFF3E0','#FF0D0805'),
    None, '主题,日落,琥珀,暖色,暗色')

# ---------- 布局 / 功能 ----------
add('minimal_focus', '极简专注 UI',
    '隐藏缩略图、面包屑、缩进参考线与底部符号栏，收紧行高，只留下编辑器',
    {
        'hideMinimap': True, 'hideBreadcrumb': True, 'hideIndentGuides': True,
        'hideSymbolBar': True, 'compact': True, 'lineHeight': 1.35,
        'fontSizeDelta': 1, 'statusText': '专注模式',
        'editorBg': '#FF111418', 'editorFg': '#FFDCE3EA',
        'gutterFg': '#FF55606C', 'cursor': '#FF7FE7FF', 'selection': '#55264F78',
        'lineHighlight': '#FF18212A', 'statusBg': '#FF123B4A', 'accent': '#FF7FE7FF'
    }, None, 'UI,极简,专注,布局')
add('writing_mode', '写作模式',
    '衬线字体 + 1.75 行高 + 2 号字号，隐藏缩略图与符号栏，暖纸底色适合长文写作',
    {
        'font': 'serif', 'lineHeight': 1.75, 'fontSizeDelta': 2, 'letterSpacing': 0.02,
        'hideMinimap': True, 'hideBreadcrumb': True, 'hideIndentGuides': True,
        'hideSymbolBar': True, 'compact': False,
        'editorBg': '#FFF9F5EC', 'editorFg': '#FF2F2A24',
        'gutterFg': '#FF8C7E6D', 'cursor': '#FFB45309', 'selection': '#33F59E0B',
        'lineHighlight': '#14B45309', 'accent': '#FFB45309',
        'modules': {
            'titleBar': {'bg': '#FFEADFC8', 'fg': '#FF2F2A24'},
            'activityBar': {'bg': '#FFF1E8D5', 'fg': '#FF2F2A24'},
            'fileDock': {'bg': '#FFF1E8D5', 'fg': '#FF2F2A24'},
            'tabBar': {'bg': '#FFE8DCC4', 'fg': '#FF2F2A24'},
            'breadcrumb': {'bg': '#FFF9F5EC', 'fg': '#FF7A6A58'},
            'statusBar': {'bg': '#FFB45309', 'fg': '#FFFFFFFF'},
            'sidebar': {'bg': '#FFF1E8D5', 'fg': '#FF2F2A24'},
            'terminal': {'bg': '#FF231D17'}
        }
    }, None, '写作,衬线字体,行高,暖色,浅色')
add('compact_workspace', '紧凑全栈界面',
    '缩小标题栏、标签栏、状态栏、活动栏与文件栏尺寸，小行高，一屏显示更多内容',
    {
        'compact': True, 'lineHeight': 1.25, 'fontSizeDelta': -1,
        'sidebarWidth': 260, 'dockWidth': 128, 'panelHeight': 140,
        'statusText': '紧凑',
        'modules': {
            'titleBar': {'height': 34, 'minHeight': 28, 'maxHeight': 52},
            'activityBar': {'width': 36, 'minWidth': 28, 'maxWidth': 48},
            'fileDock': {'width': 128, 'minWidth': 76, 'maxWidth': 200},
            'tabBar': {'height': 30, 'minHeight': 24, 'maxHeight': 44},
            'breadcrumb': {'height': 18, 'minHeight': 16, 'maxHeight': 28},
            'symbolBar': {'height': 28, 'minHeight': 20, 'maxHeight': 40},
            'statusBar': {'height': 22, 'minHeight': 16, 'maxHeight': 32},
            'sidebar': {'width': 260, 'minWidth': 180, 'maxWidth': 360},
            'terminal': {'height': 140, 'minHeight': 90, 'maxHeight': 260}
        }
    }, None, 'UI,紧凑,布局,小屏')
add('wide_workspace', '宽屏工作区',
    '增大文件栏、侧栏与终端高度，适合平板或大屏手机的多面板工作流',
    {
        'dockWidth': 180, 'sidebarWidth': 320, 'panelHeight': 220,
        'modules': {
            'titleBar': {'height': 42, 'minHeight': 34, 'maxHeight': 64},
            'fileDock': {'width': 180, 'minWidth': 120, 'maxWidth': 260},
            'tabBar': {'height': 38, 'minHeight': 30, 'maxHeight': 56},
            'statusBar': {'height': 28, 'minHeight': 20, 'maxHeight': 40},
            'sidebar': {'width': 320, 'minWidth': 240, 'maxWidth': 420},
            'terminal': {'height': 220, 'minHeight': 140, 'maxHeight': 340}
        }
    }, None, 'UI,宽屏,布局,平板')
add('status_green', '状态栏与符号栏改造',
    '墨绿色状态栏与自定义“工作区”文字，替换底部快捷符号栏',
    {
        'statusBg': '#FF1B5E20', 'statusText': '我的工作区',
        'accent': '#FF81C784', 'cursor': '#FF81C784',
        'hideBreadcrumb': True,
        'symbolBar': [';', ':', '=', '(', ')', '{', '}', '->', '=>', '<', '>', '?', '!', '&&', '||']
    }, None, 'UI,状态栏,符号栏')
add('symbol_cpp', '底部符号栏 · C/C++',
    '把符号栏换成 C/C++ 常用符号：指针、作用域、比较、位运算与自增自减',
    {
        'symbolBar': ['#', '<', '>', '(', ')', '{', '}', '[', ']', ';', '->', '::', '==', '!=', '<=', '>=', '&&', '||', '++', '--', '*', '&', '~']
    }, None, '符号栏,C++,C,输入')
add('symbol_python', '底部符号栏 · Python',
    '把符号栏换成 Python 常用符号：冒号、缩进相关符号、括号、下划线与箭头',
    {
        'symbolBar': [':', '(', ')', '[', ']', '{', '}', ',', '.', '=', '==', '!=', '+', '-', '*', '/', '%', '#', '_', '->', '"', "'", '@']
    }, None, '符号栏,Python,输入')
add('symbol_js', '底部符号栏 · JS/TS',
    '把符号栏换成 JS/TS 常用符号：箭头函数、严格相等、可选链、空值合并与展开',
    {
        'symbolBar': ['(', ')', '{', '}', '[', ']', ';', ':', '=>', '===', '!==', '&&', '||', '?.', '??', '...', '`', '"', "'", ',', '.', '+', '-']
    }, None, '符号栏,JavaScript,TypeScript,输入')
add('punctuation_arrow', '中文标点转英文 + 箭头',
    '输入中文标点自动转成代码标点，输入 -> 自动变成 →，并开启单字符补全',
    {'compact': False},
    {
        'autoClosing': True, 'completionSingleChar': True,
        'rules': [
            {'mode': 'literal', 'pattern': '，', 'replace': ','},
            {'mode': 'literal', 'pattern': '。', 'replace': '.'},
            {'mode': 'literal', 'pattern': '；', 'replace': ';'},
            {'mode': 'literal', 'pattern': '：', 'replace': ':'},
            {'mode': 'literal', 'pattern': '（', 'replace': '('},
            {'mode': 'literal', 'pattern': '）', 'replace': ')'},
            {'mode': 'literal', 'pattern': '“', 'replace': '"'},
            {'mode': 'literal', 'pattern': '”', 'replace': '"'},
            {'mode': 'literal', 'pattern': '‘', 'replace': "'"},
            {'mode': 'literal', 'pattern': '’', 'replace': "'"},
            {'mode': 'suffix', 'pattern': '->', 'replace': '→'}
        ]
    }, '输入,中文标点,箭头')
add('indent_2', '2 空格缩进',
    '统一使用 2 个空格缩进，适合 JS/TS、HTML、CSS、YAML、Python 等项目',
    {'compact': False},
    {'tabSize': 2, 'insertSpaces': True, 'autoClosing': True, 'autoIndent': True, 'completionSingleChar': True},
    '输入,缩进,2空格')
add('indent_4_tab', '4 空格缩进 / Tab',
    'Tab 宽度设为 4，使用真实 Tab 字符缩进，适合 Java/C/C++/Go 等传统项目',
    {'compact': False},
    {'tabSize': 4, 'insertSpaces': False, 'autoClosing': True, 'autoIndent': True},
    '输入,缩进,Tab,4空格')
add('auto_close', '自动闭合括号引号',
    '自动闭合括号与引号、保持自动缩进，并开启单字符补全',
    {'compact': False},
    {'autoClosing': True, 'autoIndent': True, 'completionSingleChar': True},
    '输入,自动闭合,补全')
add('line_reading', '高行距阅读',
    '1.65 行高 + 0.03 字距 + 1 号字号，提高长代码与 Markdown 阅读舒适度',
    {'lineHeight': 1.65, 'letterSpacing': 0.03, 'fontSizeDelta': 1, 'compact': False},
    None, '阅读,行高,字距')
add('terminal_boost', '终端增强布局',
    '隐藏缩略图，增大终端面板与侧栏宽度，底部终端最多可调到 460dp',
    {
        'hideMinimap': True, 'sidebarWidth': 300, 'panelHeight': 240,
        'modules': {
            'terminal': {'height': 240, 'minHeight': 140, 'maxHeight': 420},
            'sidebar': {'width': 300, 'minWidth': 220, 'maxWidth': 420}
        }
    }, None, '布局,终端,全栈')

# ---------- 写出内部插件：.vscm + 单插件 zip ----------
internal_manifest = []
for i, (key, name, desc, tags, obj) in enumerate(plugins, 1):
    text = json.dumps(obj, ensure_ascii=False, indent=2) + '\n'
    # 单文件：用中文名称便于在文件选择器中辨认
    vscm_name = f'{i:02d}-{safe_filename(name)}.vscm'
    (VSCM_DIR / vscm_name).write_text(text, encoding='utf-8')
    # zip 包：顶层文件夹 + plugin.json + index.vscm
    pkg_name = f'{i:02d}-{safe_filename(name)}'
    with zipfile.ZipFile(ZIP_DIR / f'{pkg_name}.zip', 'w', zipfile.ZIP_DEFLATED) as z:
        meta = {
            'name': name, 'version': VERSION, 'author': AUTHOR,
            'description': desc, 'tags': tags, 'main': 'index.vscm', 'type': 'internal'
        }
        z.writestr(f'{key}/plugin.json', json.dumps(meta, ensure_ascii=False, indent=2) + '\n')
        z.writestr(f'{key}/index.vscm', text)
    internal_manifest.append((i, name, '内部 UI 插件', f'{pkg_name}.zip', vscm_name, desc))

# ---------- 脚本插件包 ----------
scripts = []
def add_script(key, name, lang, desc, tags, main_name, main_content, extra=None):
    scripts.append((key, name, lang, desc, tags, main_name, main_content, extra or {}))

add_script('js_text_stats', 'JS 文本统计', 'javascript',
    '统计当前编辑器内容的行数、字符数、单词数与最长行', 'JavaScript,文本,统计',
    'index.js', '''// @name: JS 文本统计
// @desc: 统计当前编辑器内容的行数、字符数、单词数与最长行
// @version: 1.0.0
// @author: VS Code PE
var text = (typeof STDIN_TEXT !== 'undefined') ? STDIN_TEXT : '';
var lines = text.length === 0 ? [] : text.split('\\n');
var words = text.split(/\\s+/).filter(function (w) { return w.length > 0; });
var longest = 0;
for (var i = 0; i < lines.length; i++) {
  if (lines[i].length > longest) longest = lines[i].length;
}
console.log('=== JS 文本统计 ===');
console.log('行数: ' + lines.length);
console.log('字符数: ' + text.length);
console.log('单词数: ' + words.length);
console.log('最长行: ' + longest + ' 字符');
''')
add_script('js_json_format', 'JS JSON 格式化', 'javascript',
    '读取当前编辑器中的 JSON 并输出 2 空格缩进格式化结果', 'JavaScript,JSON,格式化',
    'index.js', '''// @name: JS JSON 格式化
// @desc: 读取当前编辑器中的 JSON 并输出格式化结果
// @version: 1.0.0
// @author: VS Code PE
var text = (typeof STDIN_TEXT !== 'undefined') ? STDIN_TEXT : '';
text = text.replace(/^\\s+|\\s+$/g, '');
if (!text) {
  console.log('当前编辑器为空，请先打开一个 JSON 文件。');
} else {
  try {
    var obj = JSON.parse(text);
    console.log(JSON.stringify(obj, null, 2));
  } catch (e) {
    console.log('JSON 解析失败: ' + e.message);
  }
}
''')
add_script('js_password', 'JS 密码生成器', 'javascript',
    '生成长度为 20 的随机密码，包含大小写字母、数字与安全符号', 'JavaScript,密码,随机',
    'index.js', '''// @name: JS 密码生成器
// @desc: 生成随机强密码
// @version: 1.0.0
// @author: VS Code PE
var chars = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%^&*_-+=';
var out = '';
for (var i = 0; i < 20; i++) {
  var idx = Math.floor(Math.random() * chars.length);
  out += chars.charAt(idx);
}
console.log('=== 随机密码（20 位）===');
console.log(out);
''')
add_script('sh_env_info', 'Shell 环境与时间', 'shell',
    '显示当前时间、内核、设备架构、工作目录与可用 shell', 'Shell,环境,时间',
    'index.sh', '''#!/system/bin/sh
# @name: Shell 环境与时间
# @desc: 显示当前时间、内核、设备架构与工作目录
# @version: 1.0.0
# @author: VS Code PE
echo "=== Shell 环境与时间 ==="
date
echo "PWD: $(pwd)"
echo "Kernel: $(uname -sr)"
echo "Machine: $(uname -m)"
echo "Shell: $SHELL"
''')
add_script('sh_workspace_info', 'Shell 工作区速览', 'shell',
    '输出当前插件包目录的文件数量与目录列表，用于检查插件包运行环境', 'Shell,工作区,文件',
    'index.sh', '''#!/system/bin/sh
# @name: Shell 工作区速览
# @desc: 输出当前运行目录与文件列表
# @version: 1.0.0
# @author: VS Code PE
echo "=== Shell 工作区速览 ==="
echo "当前目录: $(pwd)"
echo "文件数量: $(ls -1 | wc -l)"
echo "目录内容:"
ls -1
''')
add_script('sh_tools_check', 'Shell 工具链检查', 'shell',
    '检查 sh、python、node、git、clang、gcc、java、busybox 等命令是否可用', 'Shell,工具链,检查',
    'index.sh', '''#!/system/bin/sh
# @name: Shell 工具链检查
# @desc: 检查常用命令是否可用
# @version: 1.0.0
# @author: VS Code PE
echo "=== 常用工具检查 ==="
for c in sh python python3 node git clang gcc g++ java busybox curl wget; do
  p=$(command -v "$c" 2>/dev/null)
  if [ -n "$p" ]; then
    echo "[OK]   $c -> $p"
  else
    echo "[MISS] $c"
  fi
done
''')
add_script('cpp_primes', 'C++ 素数表', 'cpp',
    '用内置 C++ 解释器输出 2 到 100 之间的全部素数', 'C++,素数,算法',
    'index.cpp', '''// @name: C++ 素数表
// @desc: 输出 2 到 100 之间的全部素数
// @version: 1.0.0
// @author: VS Code PE
#include <iostream>
using namespace std;
int main() {
    cout << "=== 2 到 100 的素数 ===" << endl;
    int count = 0;
    for (int n = 2; n <= 100; n++) {
        int prime = 1;
        for (int d = 2; d * d <= n; d++) {
            if (n % d == 0) { prime = 0; break; }
        }
        if (prime) {
            cout << n << " ";
            count++;
        }
    }
    cout << endl << "共 " << count << " 个素数" << endl;
    return 0;
}
''')
add_script('cpp_fibonacci', 'C++ 斐波那契数列', 'cpp',
    '用内置 C++ 解释器输出前 16 项斐波那契数', 'C++,斐波那契,算法',
    'index.cpp', '''// @name: C++ 斐波那契数列
// @desc: 输出前 16 项斐波那契数
// @version: 1.0.0
// @author: VS Code PE
#include <iostream>
using namespace std;
int main() {
    cout << "=== 斐波那契前 16 项 ===" << endl;
    int a = 0, b = 1;
    for (int i = 0; i < 16; i++) {
        cout << a << " ";
        int c = a + b;
        a = b;
        b = c;
    }
    cout << endl;
    return 0;
}
''')
add_script('py_text_stats', 'Python 文本统计', 'python',
    '统计当前编辑器内容的行数、词数、字符数与平均行长', 'Python,文本,统计',
    'index.py', '''# @name: Python 文本统计
# @desc: 统计当前编辑器内容的行数、词数、字符数与平均行长
# @version: 1.0.0
# @author: VS Code PE
text = STDIN_TEXT if 'STDIN_TEXT' in globals() else ''
lines = text.splitlines()
words = text.split()
avg = 0.0
if lines:
    avg = float(sum(len(x) for x in lines)) / len(lines)
print('=== Python 文本统计 ===')
print('行数:', len(lines))
print('词数:', len(words))
print('字符数:', len(text))
print('平均行长: %.1f' % avg)
''')
add_script('py_bracket_check', 'Python 括号检查', 'python',
    '检查当前编辑器中的圆括号、方括号、花括号是否成对匹配', 'Python,括号,检查',
    'index.py', '''# @name: Python 括号检查
# @desc: 检查当前编辑器中的括号是否成对匹配
# @version: 1.0.0
# @author: VS Code PE
text = STDIN_TEXT if 'STDIN_TEXT' in globals() else ''
pairs = {')': '(', ']': '[', '}': '{'}
stack = []
bad = 0
for ch in text:
    if ch in '([{':
        stack.append(ch)
    elif ch in pairs:
        if stack and stack[-1] == pairs[ch]:
            stack.pop()
        else:
            bad += 1
print('=== Python 括号检查 ===')
if bad == 0 and len(stack) == 0:
    print('结果: 括号全部匹配')
else:
    print('不匹配闭合:', bad)
    print('未闭合数量:', len(stack))
''')
add_script('java_table', 'Java 九九乘法表', 'java',
    '用内置 Java 解释器打印九九乘法表', 'Java,乘法表,演示',
    'Table.java', '''// @name: Java 九九乘法表
// @desc: 用内置 Java 解释器打印九九乘法表
// @version: 1.0.0
// @author: VS Code PE
public class Table {
    public static void main(String[] args) {
        for (int i = 1; i <= 9; i++) {
            String row = "";
            for (int j = 1; j <= i; j++) {
                row = row + i + "x" + j + "=" + (i * j) + "  ";
            }
            System.out.println(row);
        }
    }
}
''')

for idx, (key, name, lang, desc, tags, main_name, main_content, extra) in enumerate(scripts, len(plugins) + 1):
    pkg_name = f'{idx:02d}-{name}'
    meta = {
        'name': name, 'version': VERSION, 'author': AUTHOR,
        'description': desc, 'tags': tags, 'main': main_name, 'type': 'script'
    }
    with zipfile.ZipFile(ZIP_DIR / f'{pkg_name}.zip', 'w', zipfile.ZIP_DEFLATED) as z:
        z.writestr(f'{key}/plugin.json', json.dumps(meta, ensure_ascii=False, indent=2) + '\n')
        z.writestr(f'{key}/{main_name}', main_content)
        for rel, content in extra.items():
            z.writestr(f'{key}/{rel}', content)

# ---------- 合集包说明 ----------
total = len(plugins) + len(scripts)
lines = []
lines.append('# VS Code PE v5.4.1 插件合集\n')
lines.append(f'共 **{total}** 个插件：内部 UI 插件 {len(plugins)} 个，脚本插件包 {len(scripts)} 个（JS / Shell / C++ / Python / Java）。\n')
lines.append('## 使用方法\n')
lines.append('1. 安装 VS Code PE v5.4.1（需要背景图模糊 / 液态玻璃时；普通主题在 v5.4.0 也可用）。\n')
lines.append('2. 解压本合集包；推荐直接用 MT 管理器解压到手机目录。\n')
lines.append('3. 打开 VS Code PE → 左侧扩展图标 → 顶部「文件夹」按钮（导入插件）→ 选择：\n')
lines.append('   - `ZIP插件包/` 里的单个 `.zip`：每个 zip 是一个独立插件包；\n')
lines.append('   - 或 `单文件插件-vscm/` 里的单个 `.vscm`：内部 UI 插件直接导入即启用。\n')
lines.append('4. 内部 UI 插件同一时间只建议启用一个主题（多个叠加会互相覆盖）；液态玻璃和背景图插件首次启用会自动弹出系统图片选择器，选择一张图片即可。\n')
lines.append('5. 液态玻璃 / 背景图模糊：Android 12 及以上生效；Android 11 及以下只保留半透明，不会崩溃。\n')
lines.append('6. 脚本插件包在扩展列表点击一次即可运行；Shell 插件包运行目录自动切到插件包目录。\n')
lines.append('\n## 内部 UI 插件（.vscm）\n')
lines.append('| # | 插件名称 | 类型 | 说明 |\n|---|---|---|---|')
for i, name, typ, zname, vname, desc in internal_manifest:
    lines.append(f'| {i:02d} | {name} | 内部 UI | {desc} |')
lines.append('\n## 脚本插件包（ZIP）\n')
lines.append('| # | 插件名称 | 语言 | 说明 |\n|---|---|---|---|')
for idx, (key, name, lang, desc, tags, main_name, main_content, extra) in enumerate(scripts, len(plugins) + 1):
    lines.append(f'| {idx:02d} | {name} | {lang} | {desc} |')
lines.append('\n## 重点插件说明\n')
lines.append('- **自定义背景图 / 自定义背景图 · 全屏**：`ui.backgroundImage: "@pick"`，首次启用自动选择图片；支持透明度、压暗、填充方式与作用范围；自定义背景图 · 全屏额外带 6dp 模糊。\n')
lines.append('- **液态玻璃系列（7 款）**：使用 v5.4.1 新增的 `backgroundImageBlur`（18–20dp），Android 12+ 由系统 RenderEffect 真实模糊背景图，再叠加 `#AARRGGBB` 半透明白 / 深色模块面板；亮色、暗夜、极光、樱花、海洋、赛博、琥珀可选。\n')
lines.append('- **写作模式 / 暖阳米白 / 樱花粉白**：浅色主题，包含模块配色，适合白天或长时间阅读。\n')
lines.append('- **底部符号栏三套 / 输入规则三套**：替换底部快捷符号和缩进、自动闭合、中文标点转英文。\n')
(OUT / 'README.md').write_text('\n'.join(lines) + '\n', encoding='utf-8')

# ---------- 生成给用户的合集 zip ----------
bundle = ROOT.parent / 'VS-Code-PE-v5.4.1-插件合集.zip'
if bundle.exists():
    bundle.unlink()
with zipfile.ZipFile(bundle, 'w', zipfile.ZIP_DEFLATED) as z:
    for p in sorted(OUT.rglob('*')):
        if p.is_file():
            z.write(p, 'VS-Code-PE-v5.4.1-插件合集/' + p.relative_to(OUT).as_posix())
print(f'plugins: internal={len(plugins)}, scripts={len(scripts)}, total={total}')
print('bundle:', bundle, bundle.stat().st_size)
