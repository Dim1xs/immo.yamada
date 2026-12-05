package immo.yamada.lovedays;

import android.app.AlarmManager;
import android.app.BroadcastOptions;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.Build;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Renders a small "days together" card and pushes it to the Yamada External widget.
 * This file is the reference implementation of the external widget protocol.
 */
final class LoveWidget {
    static final String YAMADA_PACKAGE = "immo.yamada";
    static final String ACTION = "immo.yamada.action.UPDATE_WIDGET";
    static final String EXTRA_TEXT = "text";
    static final String EXTRA_ICON = "icon";
    static final String EXTRA_SOURCE = "source";

    private static final String PREFS = "love_days";
    private static final String KEY_START = "start";
    private static final String KEY_TITLE = "title";
    private static final String KEY_SIZE = "size";
    private static final String SIZE_SMALL = "1x1";
    private static final String SIZE_WIDE = "2x1";
    private static final int WIDE_WIDTH = 720;
    private static final int SQUARE = 360;
    private static final int HEIGHT = 360;

    private LoveWidget() {
    }

    static LocalDate startDate(Context context) {
        String value = preferences(context).getString(KEY_START, null);
        if (value != null) {
            try {
                return LocalDate.parse(value);
            } catch (RuntimeException ignored) {
                // Fall through to today.
            }
        }
        LocalDate today = LocalDate.now();
        preferences(context).edit().putString(KEY_START, today.toString()).apply();
        return today;
    }

    static void setStartDate(Context context, LocalDate date) {
        preferences(context).edit().putString(KEY_START, date.toString()).apply();
    }

    static String title(Context context) {
        return preferences(context).getString(KEY_TITLE, "Together");
    }

    static long days(Context context) {
        return ChronoUnit.DAYS.between(startDate(context), LocalDate.now());
    }

    /** Whether to render the 1x1 (compact) card instead of the 2x1 one. */
    static boolean small(Context context) {
        return SIZE_SMALL.equals(preferences(context).getString(KEY_SIZE, SIZE_SMALL));
    }

    static void setSmall(Context context, boolean small) {
        preferences(context).edit().putString(KEY_SIZE, small ? SIZE_SMALL : SIZE_WIDE).apply();
    }

    static void update(Context context) {
        long days = days(context);
        Intent intent = new Intent(ACTION)
                .setComponent(new ComponentName(YAMADA_PACKAGE, YAMADA_PACKAGE + ".WidgetUpdateReceiver"))
                .putExtra(EXTRA_TEXT, "\u2764 " + days + " days")
                .putExtra(EXTRA_SOURCE, context.getPackageName())
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND);
        String icon = render(days, small(context));
        if (icon != null) {
            intent.putExtra(EXTRA_ICON, icon);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Let Yamada see which app sent this update when bound to a source app.
            context.sendBroadcast(intent, null,
                    BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
        } else {
            context.sendBroadcast(intent);
        }
        schedule(context);
    }

    static void schedule(Context context) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        LocalDateTime next = LocalDate.now().plusDays(1).atTime(LocalTime.of(0, 1));
        long trigger = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        PendingIntent pending = PendingIntent.getBroadcast(
                context,
                0,
                new Intent(context, UpdateReceiver.class).setAction(UpdateReceiver.ACTION_TICK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String render(long days, boolean small) {
        int width = small ? SQUARE : WIDE_WIDTH;
        Bitmap bitmap = Bitmap.createBitmap(width, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);

        Path heart = new Path();
        if (small) {
            // 1x1 layout: heart above the number.
            buildHeart(180f, 112f, 128f, heart);
            canvas.drawPath(heart, paint);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            paint.setTextSize(104f);
            canvas.drawText(Long.toString(days), 180f, 292f, paint);
        } else {
            // 2x1 layout: heart on the left, number on the right.
            buildHeart(150f, 185f, 155f, heart);
            canvas.drawPath(heart, paint);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            paint.setTextSize(132f);
            canvas.drawText(Long.toString(days), 290f, 220f, paint);
        }

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes);
        bitmap.recycle();
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
    }

    private static void buildHeart(float cx, float cy, float size, Path path) {
        float w = size;
        float h = size;
        float left = cx - w / 2f;
        float top = cy - h / 2f;
        path.reset();
        path.moveTo(left + w * .5f, top + h * .95f);
        path.cubicTo(left - w * .05f, top + h * .6f,
                left + w * .05f, top + h * .12f,
                left + w * .27f, top + h * .12f);
        path.cubicTo(left + w * .40f, top + h * .12f,
                left + w * .50f, top + h * .25f,
                left + w * .50f, top + h * .32f);
        path.cubicTo(left + w * .50f, top + h * .25f,
                left + w * .60f, top + h * .12f,
                left + w * .73f, top + h * .12f);
        path.cubicTo(left + w * .95f, top + h * .12f,
                left + w * 1.05f, top + h * .6f,
                left + w * .5f, top + h * .95f);
        path.close();
    }
}
