package com.vscodemobile.reverse;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.vscodemobile.core.Prefs;
import com.vscodemobile.util.Theme;

import java.io.File;
import java.nio.charset.StandardCharsets;

/** APK 条目编辑器：文本条目直接编辑；二进制条目十六进制预览并可替换为 UTF-8 文本覆盖 */
public class ApkEntryEditorActivity extends Activity {
    public static final String EXTRA_DIR = "project_dir";
    public static final String EXTRA_ENTRY = "entry_name";

    private ApkProject project;
    private String entryName;
    private EditText editor;
    private TextView status;
    private boolean binaryMode = false;
    private boolean isNew = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Theme.setUiScale(new Prefs(this).uiScale());
        } catch (Throwable ignored) {
        }
        String dir = getIntent().getStringExtra(EXTRA_DIR);
        entryName = getIntent().getStringExtra(EXTRA_ENTRY);
        if (dir == null || entryName == null || entryName.isEmpty()) {
            Toast.makeText(this, "参数不完整", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        LinearLayout root = ReverseUi.vertical(this);
        root.setBackgroundColor(Theme.BG_EDITOR);
        root.addView(ReverseUi.topBar(this, "APK 条目编辑器", entryName,
                this::finish, "说明", this::showHelp), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Theme.dp(this, 52)));

        status = ReverseUi.tv(this, "正在读取条目…", Theme.FG_DIM, 10.5f, true);
        status.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 12), Theme.dp(this, 6));
        status.setBackgroundColor(0xFF252526);
        root.addView(status, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        editor = new EditText(this);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setTextSize(11.5f);
        editor.setTextColor(0xFFD4D4D4);
        editor.setBackgroundColor(0x00000000);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 12), Theme.dp(this, 24));
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setEnabled(false);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Theme.BG_EDITOR);
        sv.setFillViewport(true);
        sv.addView(editor, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = ReverseUi.horizontal(this);
        bar.setBackgroundColor(0xFF252526);
        bar.setPadding(Theme.dp(this, 8), Theme.dp(this, 8), Theme.dp(this, 8), Theme.dp(this, 8));
        Button save = ReverseUi.btn(this, "保存覆盖", true);
        Button clear = ReverseUi.btn(this, "清除覆盖", false);
        Button reload = ReverseUi.btn(this, "还原原始", false);
        save.setOnClickListener(v -> saveOverride());
        clear.setOnClickListener(v -> clearOverride());
        reload.setOnClickListener(v -> loadEntry(true));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, Theme.dp(this, 42), 1f);
        blp.leftMargin = Theme.dp(this, 3);
        blp.rightMargin = Theme.dp(this, 3);
        bar.addView(save, blp);
        bar.addView(clear, new LinearLayout.LayoutParams(blp));
        bar.addView(reload, new LinearLayout.LayoutParams(blp));
        root.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        loadEntry(false);
    }

    private void loadEntry(boolean forceOriginal) {
        status.setText("正在读取条目…");
        editor.setEnabled(false);
        new Thread(() -> {
            try {
                if (project == null) project = ApkProject.load(new File(getIntent().getStringExtra(EXTRA_DIR)));
                if (forceOriginal) project.removeOverride(entryName);
                File ov = new File(project.dir(), "overrides/" + entryName);
                byte[] original = project.readEntry(entryName);
                isNew = original == null;
                byte[] data = (!forceOriginal && ov.isFile()) ? readFile(ov) : original;
                if (data == null) data = new byte[0];
                String text = ApkProject.toText(data);
                binaryMode = text == null;
                final String content = binaryMode ? hexPreview(data) : text;
                final long size = data.length;
                runOnUiThread(() -> {
                    editor.setEnabled(true);
                    if (binaryMode) {
                        editor.setText("// 二进制条目仅预览前 32 KB，原始大小 " + size + " 字节\n"
                                + "// 可直接在下方输入 UTF-8 文本作为覆盖内容写入；留空保存为空文件\n\n" + content);
                    } else {
                        editor.setText(content);
                    }
                    updateStatus(size);
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    status.setText("读取失败：" + t.getMessage());
                    Toast.makeText(this, "读取失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "entry-load").start();
    }

    private void updateStatus(long size) {
        if (project == null) return;
        File ov = new File(project.dir(), "overrides/" + entryName);
        String ovs = ov.isFile() ? "覆盖 " + ov.length() + " B" : "未覆盖";
        String mode = isNew ? "新增条目" : (binaryMode ? "二进制预览" : "文本条目");
        status.setText(mode + " · " + size + " B · " + ovs);
    }

    private void saveOverride() {
        if (project == null) return;
        String text = editor.getText().toString();
        if (binaryMode) {
            // 二进制预览区不应作为覆盖内容；仅取预览头部之后由用户输入的内容不现实，提示在预览区外编辑。
            // 为保持界面简单，二进制条目编辑前请先点击「转为文本覆盖」。
            showBinaryReplaceDialog();
            return;
        }
        try {
            project.putTextEntry(entryName, text);
            updateStatus(text.getBytes(StandardCharsets.UTF_8).length);
            Toast.makeText(this, "已写入覆盖：" + entryName, Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "保存失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showBinaryReplaceDialog() {
        EditText input = new EditText(this);
        input.setHint("输入要替换该二进制条目的 UTF-8 文本");
        input.setTextColor(Theme.FG);
        input.setHintTextColor(Theme.FG_DIM);
        input.setBackgroundColor(Theme.BG_INPUT);
        input.setPadding(Theme.dp(this, 10), Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8));
        new AlertDialog.Builder(this)
                .setTitle("替换二进制条目")
                .setMessage("当前条目为二进制内容，直接编辑会破坏格式。可在下方输入新的 UTF-8 文本作为覆盖内容（保存后以文本字节写入）。")
                .setView(input)
                .setPositiveButton("保存覆盖", (d, w) -> {
                    String text = input.getText().toString();
                    try {
                        project.putTextEntry(entryName, text);
                        updateStatus(text.getBytes(StandardCharsets.UTF_8).length);
                        Toast.makeText(this, "已写入覆盖：" + entryName, Toast.LENGTH_SHORT).show();
                    } catch (Throwable t) {
                        Toast.makeText(this, "保存失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void clearOverride() {
        if (project == null) return;
        try {
            project.removeOverride(entryName);
            if (isNew) {
                Toast.makeText(this, "已取消新增条目", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            loadEntry(false);
            Toast.makeText(this, "已清除覆盖", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "操作失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("条目编辑器说明")
                .setMessage("• 文本条目（XML / JSON / 脚本 / 配置等）可直接修改并以 UTF-8 字节写入项目覆盖\n"
                        + "• 二进制条目以十六进制预览，可输入 UTF-8 文本进行替换覆盖（不会解析为图片/资源格式）\n"
                        + "• 覆盖不会改动原始 APK；点击「重打包签名」时才会合并覆盖并重新签名\n"
                        + "• AndroidManifest.xml 请使用「Manifest 编辑器」修改，避免破坏 AXML 二进制结构")
                .setPositiveButton("好", null)
                .show();
    }

    private static byte[] readFile(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String hexPreview(byte[] data) {
        int n = Math.min(data.length, 32768);
        StringBuilder sb = new StringBuilder(n * 4);
        for (int off = 0; off < n; off += 16) {
            sb.append(String.format("%08x  ", off));
            StringBuilder ascii = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                if (off + i < n) {
                    int b = data[off + i] & 0xff;
                    sb.append(String.format("%02x ", b));
                    ascii.append(b >= 32 && b < 127 ? (char) b : '.');
                } else {
                    sb.append("   ");
                }
                if (i == 7) sb.append(' ');
            }
            sb.append(" |").append(ascii).append("|\n");
        }
        if (data.length > n) sb.append("\n// 预览已截断，剩余 ").append(data.length - n).append(" 字节\n");
        return sb.toString();
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}