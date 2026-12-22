/*
 * vscm-api —— VS Code PE 的脚本能力客户端（类 Termux:API）
 *
 * 编译（arm64-v8a 静态可执行文件）：
 *   aarch64-linux-android28-clang -static -O2 -Wall -o vscm-api tools/vscm-api.c
 *
 * 协议：连接 127.0.0.1:<port>，读取 /data/data/com.vscodemobile/files/vscm-api.conf
 *   第一行：AUTH <token>
 *   第二行：<cmd>\t<base64(arg1)>\t<base64(arg2)>
 *   响应：  OK\t<base64(data)> 或 ERR\t<base64(message)>
 */
#include <arpa/inet.h>
#include <errno.h>
#include <netinet/in.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <unistd.h>

#define DEFAULT_CONF "/data/data/com.vscodemobile/files/vscm-api.conf"
#define MAX_LINE (1024 * 1024)

static const char B64[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

static char *b64_encode(const unsigned char *in, size_t n) {
    size_t out = ((n + 2) / 3) * 4 + 1;
    char *s = (char *) malloc(out);
    if (!s) return NULL;
    size_t i = 0, j = 0;
    while (i + 2 < n) {
        uint32_t t = ((uint32_t) in[i] << 16) | ((uint32_t) in[i + 1] << 8) | in[i + 2];
        s[j++] = B64[(t >> 18) & 63];
        s[j++] = B64[(t >> 12) & 63];
        s[j++] = B64[(t >> 6) & 63];
        s[j++] = B64[t & 63];
        i += 3;
    }
    if (i < n) {
        uint32_t t = ((uint32_t) in[i] << 16);
        if (i + 1 < n) t |= ((uint32_t) in[i + 1] << 8);
        s[j++] = B64[(t >> 18) & 63];
        s[j++] = B64[(t >> 12) & 63];
        s[j++] = (i + 1 < n) ? B64[(t >> 6) & 63] : '=';
        s[j++] = '=';
    }
    s[j] = '\0';
    return s;
}

static int b64_val(int c) {
    if (c >= 'A' && c <= 'Z') return c - 'A';
    if (c >= 'a' && c <= 'z') return c - 'a' + 26;
    if (c >= '0' && c <= '9') return c - '0' + 52;
    if (c == '+') return 62;
    if (c == '/') return 63;
    return -1;
}

static unsigned char *b64_decode(const char *s, size_t *out_len) {
    size_t n = strlen(s);
    unsigned char *o = (unsigned char *) malloc(n * 3 / 4 + 4);
    if (!o) return NULL;
    size_t k = 0;
    uint32_t buf = 0;
    int bits = 0;
    for (size_t i = 0; i < n; i++) {
        int v = b64_val((unsigned char) s[i]);
        if (v < 0) continue;
        buf = (buf << 6) | (uint32_t) v;
        bits += 6;
        if (bits >= 8) {
            bits -= 8;
            o[k++] = (unsigned char) ((buf >> bits) & 0xFF);
        }
    }
    o[k] = '\0';
    *out_len = k;
    return o;
}

static void print_help(void) {
    printf("vscm-api —— VS Code PE 脚本能力桥（类 Termux:API）\n"
           "\n用法：vscm-api <命令> [参数...]\n"
           "  toast <文本>               在屏幕上弹出 Toast\n"
           "  notify <标题> <内容>       发送系统通知（Android 13+ 需通知权限）\n"
           "  vibrate [毫秒]             震动（默认 400ms）\n"
           "  clipboard get|set <文本>   读取/写入系统剪贴板\n"
           "  battery                    打印电量与充电状态\n"
           "  open <URL>                 用系统浏览器/应用打开链接\n"
           "  share <文本>               调用系统分享面板\n"
           "  overlay <文本> [毫秒]      显示可拖动悬浮窗（默认 4000ms，0=点击关闭；需悬浮窗权限）\n"
           "  overlay-status             查看悬浮窗权限是否已授予\n"
           "  help                       显示本帮助\n"
           "\n快捷别名（安装工具链后自动生成在 PATH 中）：\n"
           "  vscm-toast / vscm-notify / vscm-vibrate / vscm-clipboard / vscm-battery\n"
           "  vscm-open / vscm-share / vscm-overlay\n"
           "\n示例脚本：\n"
           "  #!/data/data/com.termux/files/usr/bin/bash\n"
           "  vscm-toast 'Hello from VS Code PE'\n"
           "  vscm-notify '构建完成' 'exit code = 0'\n"
           "  vscm-vibrate 300\n"
           "  vscm-overlay '悬浮窗运行中…' 5000\n");
}

static int read_conf(const char *path, int *port, char *token, size_t tok_sz) {
    FILE *f = fopen(path, "r");
    if (!f) return -1;
    *port = 0;
    token[0] = '\0';
    char line[512];
    while (fgets(line, sizeof(line), f)) {
        char *nl = strchr(line, '\n');
        if (nl) *nl = '\0';
        if (strncmp(line, "port=", 5) == 0) {
            *port = atoi(line + 5);
        } else if (strncmp(line, "token=", 6) == 0) {
            snprintf(token, tok_sz, "%s", line + 6);
        }
    }
    fclose(f);
    return (*port > 0 && (*port < 65536) && token[0]) ? 0 : -1;
}

static ssize_t read_line(int fd, char *buf, size_t cap) {
    size_t len = 0;
    while (len + 1 < cap) {
        char ch;
        ssize_t r = recv(fd, &ch, 1, 0);
        if (r == 0) break;
        if (r < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        if (ch == '\n') break;
        if (ch != '\r') buf[len++] = ch;
    }
    buf[len] = '\0';
    return (ssize_t) len;
}

static int write_all(int fd, const char *data, size_t n) {
    size_t off = 0;
    while (off < n) {
        ssize_t w = send(fd, data + off, n - off, 0);
        if (w < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        off += (size_t) w;
    }
    return 0;
}

static char *join_args(int argc, char **argv, int from) {
    size_t total = 1;
    for (int i = from; i < argc; i++) total += strlen(argv[i]) + 1;
    char *s = (char *) malloc(total);
    if (!s) return NULL;
    s[0] = '\0';
    for (int i = from; i < argc; i++) {
        if (i > from) strcat(s, " ");
        strcat(s, argv[i]);
    }
    return s;
}

int main(int argc, char **argv) {
    if (argc < 2 || strcmp(argv[1], "help") == 0 || strcmp(argv[1], "--help") == 0
        || strcmp(argv[1], "-h") == 0) {
        print_help();
        return 0;
    }
    const char *cmd = argv[1];
    char *arg1 = NULL;
    char *arg2 = NULL;
    if (strcmp(cmd, "notify") == 0) {
        /* notify <title> <content...>；省略标题时用 VS Code PE */
        if (argc < 3) {
            fprintf(stderr, "vscm-api: notify 需要至少一个参数：notify <标题> <内容>\n");
            return 2;
        }
        if (argc == 3) {
            arg1 = strdup("VS Code PE");
            arg2 = strdup(argv[2]);
        } else {
            arg1 = strdup(argv[2]);
            arg2 = join_args(argc, argv, 3);
        }
    } else if (strcmp(cmd, "overlay") == 0) {
        if (argc < 3) {
            fprintf(stderr, "vscm-api: overlay 需要文本参数：overlay <文本> [毫秒]\n");
            return 2;
        }
        arg1 = strdup(argv[2]);
        arg2 = argc >= 4 ? strdup(argv[3]) : strdup("4000");
    } else if (strcmp(cmd, "clipboard") == 0) {
        if (argc < 3) {
            fprintf(stderr, "vscm-api: 用法：clipboard get | clipboard set <文本>\n");
            return 2;
        }
        arg1 = strdup(argv[2]);
        arg2 = argc >= 4 ? join_args(argc, argv, 3) : strdup("");
        if (strcmp(arg1, "set") == 0 && argc < 4) arg2 = strdup("");
    } else if (strcmp(cmd, "vibrate") == 0) {
        arg1 = argc >= 3 ? strdup(argv[2]) : strdup("400");
        arg2 = strdup("");
    } else if (strcmp(cmd, "battery") == 0 || strcmp(cmd, "overlay-status") == 0) {
        arg1 = strdup("");
        arg2 = strdup("");
    } else {
        /* toast / open / share 等：把剩余参数合并为一个字符串 */
        if (argc < 3) {
            fprintf(stderr, "vscm-api: %s 需要参数，运行 vscm-api help 查看用法\n", cmd);
            return 2;
        }
        arg1 = join_args(argc, argv, 2);
        arg2 = strdup("");
    }
    if (!arg1 || !arg2) {
        fprintf(stderr, "vscm-api: 内存不足\n");
        return 1;
    }
    const char *conf = getenv("VSCM_API_CONF");
    if (!conf || !conf[0]) conf = DEFAULT_CONF;
    int port = 0;
    char token[256];
    if (read_conf(conf, &port, token, sizeof(token)) != 0) {
        fprintf(stderr, "vscm-api: 无法读取配置 %s（请先启动 VS Code PE 应用）\n", conf);
        return 1;
    }

    int fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd < 0) {
        perror("vscm-api: socket");
        return 1;
    }
    struct timeval tv;
    tv.tv_sec = 10;
    tv.tv_usec = 0;
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv));
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons((uint16_t) port);
    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    if (connect(fd, (struct sockaddr *) &addr, sizeof(addr)) != 0) {
        fprintf(stderr, "vscm-api: 无法连接本机服务（port=%d）：%s\n请确认 VS Code PE 应用仍在运行。\n", port, strerror(errno));
        close(fd);
        return 1;
    }

    char *b1 = b64_encode((const unsigned char *) arg1, strlen(arg1));
    char *b2 = b64_encode((const unsigned char *) arg2, strlen(arg2));
    if (!b1 || !b2) {
        fprintf(stderr, "vscm-api: 编码失败\n");
        close(fd);
        return 1;
    }
    size_t need = strlen(token) + strlen(cmd) + strlen(b1) + strlen(b2) + 32;
    char *req = (char *) malloc(need);
    if (!req) {
        fprintf(stderr, "vscm-api: 内存不足\n");
        close(fd);
        return 1;
    }
    int rl = snprintf(req, need, "AUTH %s\n%s\t%s\t%s\n", token, cmd, b1, b2);
    int wr = write_all(fd, req, (size_t) rl);
    free(req);
    free(b1);
    free(b2);
    if (wr != 0) {
        fprintf(stderr, "vscm-api: 发送请求失败：%s\n", strerror(errno));
        close(fd);
        return 1;
    }

    char *resp = (char *) malloc(MAX_LINE);
    if (!resp) {
        close(fd);
        return 1;
    }
    ssize_t n = read_line(fd, resp, MAX_LINE);
    close(fd);
    if (n < 0) {
        fprintf(stderr, "vscm-api: 读取响应失败：%s\n", strerror(errno));
        free(resp);
        return 1;
    }
    char *tab = strchr(resp, '\t');
    int ok = 0;
    char *payload = "";
    if (tab) {
        *tab = '\0';
        payload = tab + 1;
        ok = strcmp(resp, "OK") == 0;
        if (!ok && strcmp(resp, "ERR") != 0) ok = 0;
    } else {
        payload = resp;
        ok = 0;
    }
    size_t dl = 0;
    unsigned char *dec = b64_decode(payload, &dl);
    if (!dec) {
        fprintf(stderr, "vscm-api: 响应解码失败\n");
        free(resp);
        return 1;
    }
    if (ok) {
        if (dl > 0) {
            fwrite(dec, 1, dl, stdout);
            if (dec[dl - 1] != '\n') fputc('\n', stdout);
        } else {
            printf("ok\n");
        }
    } else {
        fprintf(stderr, "vscm-api: %s\n", dl > 0 ? (char *) dec : "请求失败");
    }
    free(dec);
    free(resp);
    free(arg1);
    free(arg2);
    return ok ? 0 : 1;
}
