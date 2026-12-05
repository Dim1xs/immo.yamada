package immo.yamada.lovedays;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;

public class MainActivity extends Activity {
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        float density = getResources().getDisplayMetrics().density;
        int padding = (int) (24 * density);
        int gap = (int) (12 * density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(padding, padding, padding, padding);

        status = new TextView(this);
        status.setTextSize(18f);
        root.addView(status, matchWrap());

        Button date = new Button(this);
        date.setText("Choose start date");
        date.setOnClickListener(view -> pickDate());
        root.addView(date, matchWrap(gap));

        Button update = new Button(this);
        update.setText("Update widget now");
        update.setOnClickListener(view -> {
            LoveWidget.update(this);
            refresh();
        });
        root.addView(update, matchWrap(gap));

        Button open = new Button(this);
        open.setText("Open Yamada widget settings");
        open.setOnClickListener(view -> openYamada());
        root.addView(open, matchWrap(gap));

        setContentView(root);
        LoveWidget.update(this);
        refresh();
    }

    private LinearLayout.LayoutParams matchWrap() {
        return matchWrap(0);
    }

    private LinearLayout.LayoutParams matchWrap(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        params.topMargin = topMargin;
        return params;
    }

    private void pickDate() {
        LocalDate current = LoveWidget.startDate(this);
        new DatePickerDialog(
                this,
                (view, year, month, day) -> {
                    LoveWidget.setStartDate(this, LocalDate.of(year, month + 1, day));
                    LoveWidget.update(this);
                    refresh();
                },
                current.getYear(),
                current.getMonthValue() - 1,
                current.getDayOfMonth()
        ).show();
    }

    private void openYamada() {
        Intent intent = new Intent("immo.yamada.action.EDIT_WIDGETS")
                .setComponent(new ComponentName("immo.yamada", "immo.yamada.MainActivity"));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, "Yamada is not installed.", Toast.LENGTH_SHORT).show();
        }
    }

    private void refresh() {
        status.setText(
                "Start date: " + LoveWidget.startDate(this)
                        + "\nDays together: " + LoveWidget.days(this)
                        + "\n\nIn Yamada: Lock screen widgets > Add widget > External."
        );
    }
}
