package com.vscodemobile.reverse;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.vscodemobile.core.Prefs;
import com.vscodemobile.util.Theme;

import java.io.File;

/** AndroidManifest.xml 可视化文本编辑器：解码 AXML → 编辑 → 回编二进制覆盖 */
public class ManifestEditorActivity extends Activity {
    public static final String EXTRA_DIR = "project_dir";

    private ApkProject project;
    private EditText editor;
    private TextView status;
    private boolean loading = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Theme.setUiScale(new Prefs(this).uiScale());
        } catch (Throwable ignored) {
        }
        String dir = getIntent().getStringExtra(EXTRA_DIR);
        if (dir == null) {
            Toast.makeText(this, "缺少项目目录", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        LinearLayout root = ReverseUi.vertical(this);
        root.setBackgroundColor(Theme.BG_EDITOR);
        root.addView(ReverseUi.topBar(this, "Manifest 编辑器", "AndroidManifest.xml · AXML 解码 / 回编",
                this::finish, "说明", this::showHelp), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Theme.dp(this, 52)));

        status = ReverseUi.tv(this, "正在加载项目…", Theme.FG_DIM, 10.5f, true);
        status.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 12), Theme.dp(this, 6));
        status.setBackgroundColor(0xFF252526);
        root.addView(status, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setBackgroundColor(Theme.BG_EDITOR);
        hsv.setFillViewport(true);
        editor = new EditText(this);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setTextSize(11.5f);
        editor.setTextColor(0xFFD4D4D4);
        editor.setBackgroundColor(0x00000000);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 16), Theme.dp(this, 24));
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        editor.setHorizontallyScrolling(true);
        editor.setEnabled(false);
        hsv.addView(editor, new HorizontalScrollView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(hsv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = ReverseUi.horizontal(this);
        bar.setBackgroundColor(0xFF252526);
        bar.setPadding(Theme.dp(this, 8), Theme.dp(this, 8), Theme.dp(this, 8), Theme.dp(this, 8));
        android.widget.Button save = ReverseUi.btn(this, "保存覆盖", true);
        android.widget.Button reset = ReverseUi.btn(this, "重载原始", false);
        android.widget.Button clear = ReverseUi.btn(this, "清除覆盖", false);
        save.setOnClickListener(v -> saveOverride());
        reset.setOnClickListener(v -> resetOriginal());
        clear.setOnClickListener(v -> clearOverride());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, Theme.dp(this, 42), 1f);
        blp.leftMargin = Theme.dp(this, 3);
        blp.rightMargin = Theme.dp(this, 3);
        bar.addView(save, blp);
        bar.addView(reset, new LinearLayout.LayoutParams(blp));
        bar.addView(clear, new LinearLayout.LayoutParams(blp));
        root.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);

        new Thread(() -> {
            try {
                ApkProject p = ApkProject.load(new File(dir));
                String text = p.manifestText();
                runOnUiThread(() -> {
                    project = p;
                    editor.setText(text);
                    editor.setEnabled(true);
                    loading = false;
                    updateStatus(text.length());
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    status.setText("加载失败：" + t.getMessage());
                    Toast.makeText(this, "加载失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "manifest-load").start();
    }

    private void updateStatus(int chars) {
        File bin = new File(project.workDir(), "AndroidManifest.xml.bin");
        String ov = bin.isFile() ? "存在二进制覆盖（" + bin.length() + " 字节）" : "尚未生成二进制覆盖（使用原始 Manifest）";
        status.setText("字符数：" + chars + "  ·  " + ov);
    }

    private void saveOverride() {
        if (project == null || loading) return;
        String text = editor.getText().toString();
        try {
            int n = project.setManifestText(text);
            updateStatus(text.length());
            new AlertDialog.Builder(this)
                    .setTitle("已保存 Manifest 覆盖")
                    .setMessage("AXML 回编成功：" + n + " 字节\n\n返回 APK 逆向工作室后点击「重打包签名」，修改会写入新的 APK。\n\n提示：保留文件中的 vscm-resmap / vscm-attrtypes 注释可确保自定义属性 ID 正确回编。")
                    .setPositiveButton("好", null)
                    .show();
        } catch (Throwable t) {
            new AlertDialog.Builder(this)
                    .setTitle("回编失败")
                    .setMessage("请检查 XML 标签是否闭合、属性名是否在元数据注释中已登记。\n\n" + t.getMessage())
                    .setPositiveButton("好", null)
                    .show();
        }
    }

    private void resetOriginal() {
        if (project == null || loading) return;
        try {
            String text = project.resetManifestText();
            editor.setText(text);
            updateStatus(text.length());
            Toast.makeText(this, "已还原为原始 Manifest，并清除二进制覆盖", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "还原失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void clearOverride() {
        if (project == null) return;
        project.clearManifestOverride();
        updateStatus(editor.getText().length());
        Toast.makeText(this, "已清除二进制 Manifest 覆盖", Toast.LENGTH_SHORT).show();
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("Manifest 编辑器说明")
                .setMessage("• 文本由二进制 AndroidManifest.xml 解码得到，可直接修改标签与属性\n"
                        + "• 保存时会调用 AXML 编码器重新生成二进制 Manifest，并保存为项目覆盖\n"
                        + "• 颜色/字符串等 @0x 引用保持十六进制 ID 形式，回编后由资源表解析\n"
                        + "• 文件头的 vscm-resmap / vscm-attrtypes 注释保存了原始属性 ID 映射，请勿删除\n"
                        + "• 回编服务端通过「重打包签名」生成新 APK，仅用于自有应用或已获授权的安全审计")
                .setPositiveButton("好", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}