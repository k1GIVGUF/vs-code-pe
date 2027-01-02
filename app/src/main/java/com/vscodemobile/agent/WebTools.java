package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.core.Net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 联网能力：web_search（DuckDuckGo HTML / Bing 回退）与 web_fetch（网页正文提取）。 */
public final class WebTools {
    private static final String UA = "Mozilla/5.0 (Linux; Android 13; VS Code PE) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    private WebTools() {
    }

    public static byte[] download(Context c, String urlStr, int maxBytes, String accept) throws IOException {
        URL url = new URL(urlStr);
        String proto = url.getProtocol().toLowerCase(Locale.ROOT);
        if (!proto.equals("http") && !proto.equals("https")) throw new IOException("只支持 http/https");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", UA);
        if (accept != null) conn.setRequestProperty("Accept", accept);
        if (c != null) {
            try {
                Net.apply(c, conn);
            } catch (Exception ignored) {
            }
        }
        int code = conn.getResponseCode();
        if (code < 200 || code >= 400) {
            conn.disconnect();
            throw new IOException("HTTP " + code);
        }
        InputStream in = conn.getInputStream();
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > maxBytes) break;
            }
            return bos.toByteArray();
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            conn.disconnect();
        }
    }

    public static String getText(Context c, String urlStr, int maxBytes, String accept) throws IOException {
        byte[] data = download(c, urlStr, maxBytes, accept);
        return decode(data, null);
    }

    private static String decode(byte[] data, String contentType) {
        String cs = "UTF-8";
        if (contentType != null) {
            Matcher m = Pattern.compile("charset=([\\w\\-]+)", Pattern.CASE_INSENSITIVE).matcher(contentType);
            if (m.find()) cs = m.group(1);
        } else {
            String head = new String(data, 0, Math.min(data.length, 2048), StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
            Matcher m = Pattern.compile("charset=[\"']?([\\w\\-]+)").matcher(head);
            if (m.find()) cs = m.group(1);
        }
        try {
            return new String(data, cs);
        } catch (Exception e) {
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    /** 搜索：返回编号结果列表（标题、链接、摘要），失败时回退 Bing。 */
    public static String search(Context c, String query, int count) {
        if (query == null || query.trim().isEmpty()) return "错误：缺少搜索关键词";
        int n = Math.max(1, Math.min(count <= 0 ? 6 : count, 10));
        try {
            String r = searchDdg(c, query, n);
            if (r != null && !r.isEmpty()) return r;
        } catch (Exception ignored) {
        }
        try {
            String r = searchBing(c, query, n);
            if (r != null && !r.isEmpty()) return r;
        } catch (Exception e) {
            return "错误：搜索失败 " + e.getMessage();
        }
        return "未找到结果（网络可能不可达或搜索源被拦截）";
    }

    private static String searchDdg(Context c, String query, int n) throws Exception {
        String url = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(query, "UTF-8") + "&kl=wt-wt";
        String html = getText(c, url, 900_000, "text/html");
        List<String[]> items = new ArrayList<String[]>();
        Pattern a = Pattern.compile("<a[^>]*class=\"[^\"]*result__a[^\"]*\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
        Matcher ma = a.matcher(html);
        List<Integer> starts = new ArrayList<Integer>();
        List<String> urls = new ArrayList<String>();
        List<String> titles = new ArrayList<String>();
        while (ma.find()) {
            starts.add(ma.start());
            urls.add(unescape(ma.group(1)));
            titles.add(htmlToText(ma.group(2)).trim());
        }
        Pattern snip = Pattern.compile("<a[^>]*class=\"[^\"]*result__snippet[^\"]*\"[^>]*>(.*?)</a>", Pattern.DOTALL);
        Matcher ms = snip.matcher(html);
        List<Integer> snipPos = new ArrayList<Integer>();
        List<String> snips = new ArrayList<String>();
        while (ms.find()) {
            snipPos.add(ms.start());
            snips.add(htmlToText(ms.group(1)).trim());
        }
        for (int i = 0; i < urls.size() && items.size() < n; i++) {
            String u = urls.get(i);
            int idx = u.indexOf("uddg=");
            if (idx >= 0) {
                int amp = u.indexOf('&', idx);
                String enc = amp > 0 ? u.substring(idx + 5, amp) : u.substring(idx + 5);
                try {
                    u = java.net.URLDecoder.decode(enc, "UTF-8");
                } catch (Exception ignored) {
                }
            }
            String s = "";
            int pos = starts.get(i);
            for (int j = 0; j < snipPos.size(); j++) {
                if (snipPos.get(j) > pos) {
                    s = snips.get(j);
                    break;
                }
            }
            if (u.startsWith("http")) items.add(new String[]{titles.get(i), u, s});
        }
        if (items.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            String[] it = items.get(i);
            sb.append(i + 1).append(". ").append(it[0]).append("\n   ").append(it[1]).append("\n   ").append(it[2]).append("\n");
        }
        return sb.toString();
    }

    private static String searchBing(Context c, String query, int n) throws Exception {
        String url = "https://www.bing.com/search?q=" + URLEncoder.encode(query, "UTF-8") + "&setlang=zh-CN";
        String html = getText(c, url, 900_000, "text/html");
        List<String[]> items = new ArrayList<String[]>();
        Pattern li = Pattern.compile("<li class=\"b_algo\".*?</li>", Pattern.DOTALL);
        Matcher m = li.matcher(html);
        while (m.find() && items.size() < n) {
            String block = m.group();
            String title = "", href = "", snip = "";
            Matcher mt = Pattern.compile("<h2[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(block);
            if (mt.find()) {
                href = unescape(mt.group(1));
                title = htmlToText(mt.group(2)).trim();
            }
            Matcher mp = Pattern.compile("<p[^>]*>(.*?)</p>", Pattern.DOTALL).matcher(block);
            if (mp.find()) snip = htmlToText(mp.group(1)).trim();
            if (!href.isEmpty()) items.add(new String[]{title, href, snip});
        }
        if (items.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            String[] it = items.get(i);
            sb.append(i + 1).append(". ").append(it[0]).append("\n   ").append(it[1]).append("\n   ").append(it[2]).append("\n");
        }
        return sb.toString();
    }

    /** 抓取网页并提取正文文本。 */
    public static String fetch(Context c, String url, int maxChars) {
        if (url == null || !url.startsWith("http")) return "错误：url 必须以 http:// 或 https:// 开头";
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,text/plain,*/*");
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
            try {
                Net.apply(c, conn);
            } catch (Exception ignored) {
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) return "错误：HTTP " + code;
            String ct = conn.getContentType();
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 1_500_000) break;
            }
            in.close();
            conn.disconnect();
            String text = decode(bos.toByteArray(), ct);
            String body = text;
            if (ct == null || ct.contains("html") || text.trim().startsWith("<")) {
                body = extractMain(htmlToText(text));
            }
            int limit = maxChars <= 0 ? 12000 : Math.min(maxChars, 40000);
            if (body.length() > limit) body = body.substring(0, limit) + "\n…（已截断，原文 " + body.length() + " 字符）";
            return "来源：" + url + "\n\n" + body;
        } catch (Exception e) {
            return "错误：抓取失败 " + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private static String extractMain(String raw) {
        String s = raw.replace("\r", "");
        StringBuilder sb = new StringBuilder();
        String[] lines = s.split("\n");
        for (String l : lines) {
            String t = l.trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(t);
        }
        return sb.toString();
    }

    /** 粗略 HTML 转文本：去 script/style、块级标签换行、去标签、反转义。 */
    public static String htmlToText(String html) {
        if (html == null) return "";
        String s = html;
        s = s.replaceAll("(?is)<script[^>]*>.*?</script>", " ");
        s = s.replaceAll("(?is)<style[^>]*>.*?</style>", " ");
        s = s.replaceAll("(?is)<noscript[^>]*>.*?</noscript>", " ");
        s = s.replaceAll("(?is)<!--.*?-->", " ");
        s = s.replaceAll("(?i)<(br|/p|/div|/li|/tr|/h[1-6]|/section|/article)[^>]*>", "\n");
        s = s.replaceAll("(?i)<(p|div|li|tr|h[1-6]|section|article)[^>]*>", "\n");
        s = s.replaceAll("<[^>]+>", " ");
        s = unescape(s);
        s = s.replace('\u00A0', ' ');
        s = s.replaceAll("[ \\t]+", " ");
        s = s.replaceAll("\\n\\s*\\n+", "\n");
        return s.trim();
    }

    public static String unescape(String s) {
        if (s == null) return "";
        String r = s;
        r = r.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&#x27;", "'").replace("&apos;", "'").replace("&mdash;", "—").replace("&ndash;", "–");
        Matcher m = Pattern.compile("&#(x?)([0-9a-fA-F]+);").matcher(r);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            try {
                int cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16);
                m.appendReplacement(sb, new String(Character.toChars(cp)));
            } catch (Exception e) {
                m.appendReplacement(sb, m.group(0));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
