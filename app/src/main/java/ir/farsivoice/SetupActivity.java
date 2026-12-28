package ir.farsivoice;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Three setup steps plus a box to try the keyboard. */
public class SetupActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setFitsSystemWindows(true);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView help = new TextView(this);
        help.setText("سه مرحله را انجام دهید، سپس در کادر پایین امتحان کنید.\nهمه چیز روی گوشی پردازش می‌شود.");
        help.setTextSize(16);
        root.addView(help);

        button(root, "۱. اجازه‌ی میکروفون",
                v -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1));
        button(root, "۲. فعال کردن کیبورد",
                v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button(root, "۳. انتخاب کیبورد",
                v -> getSystemService(InputMethodManager.class).showInputMethodPicker());

        EditText box = new EditText(this);
        box.setHint("اینجا امتحان کنید");
        box.setMinLines(4);
        root.addView(box);
        setContentView(root);
    }

    private void button(LinearLayout root, String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(l);
        root.addView(b);
    }
}
