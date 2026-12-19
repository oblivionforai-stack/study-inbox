package net.studyinbox.schedule;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public final class ImportActivity extends Activity {
    static final String PASTE = "net.studyinbox.schedule.PASTE";
    static final String PICK = "net.studyinbox.schedule.PICK";
    private static final int PICK_REQUEST = 41;
    private static final int MAX_TEXT = 30000;
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private Ui ui;
    private ScheduleStore store;
    private EditText source;
    private TextView status, saveButton;
    private LinearLayout cards;
    private final List<Row> rows = new ArrayList<>();
    private String parsedSource = "";
    private boolean pasteWhenFocused, completed;
    private int imageJobs;
    private ScreenshotOcr ocr;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new ScheduleStore(this);
        ui = new Ui(this);
        ui.add(ui.body, ui.text("导入日程", 27, Ui.INK, true), 0);
        LinearLayout commands = ui.row(ui.body, 12);
        ui.weight(commands, ui.button("追加剪贴板", false, this::paste), 0);
        ui.weight(commands, ui.button("追加截图", false, this::chooseImages), 8);
        ui.add(ui.body, ui.text("原文", 13, Ui.MUTED, true), 13);
        source = edit("粘贴或输入群通知", store.draft(), true);
        source.setMinLines(2);
        source.setMaxLines(5);
        source.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_TEXT)});
        ui.add(ui.body, source, 5);
        LinearLayout utilities = ui.row(ui.body, 8);
        ui.weight(utilities, ui.button("识别原文", false, this::recognizeManually), 0);
        ui.weight(utilities, ui.button("清空草稿", false, this::confirmClear), 8);
        status = ui.text("", 13, Ui.MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);
        ui.add(ui.body, status, 8);
        cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.VERTICAL);
        ui.add(ui.body, cards, 10);

        LinearLayout bottom = ui.row(ui.page, 0);
        bottom.setPadding(ui.dp(16), ui.dp(5), ui.dp(16), ui.dp(9));
        ui.weight(bottom, ui.button("暂存并返回", false, this::finish), 0);
        saveButton = ui.button("保存到日程", true, this::save);
        ui.weight(bottom, saveButton, 8);
        parse();
        if (state == null) consume(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        consume(intent);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && pasteWhenFocused) {
            pasteWhenFocused = false;
            paste();
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (!completed) store.draft(source.getText().toString());
    }

    @Override protected void onDestroy() {
        if (ocr != null) ocr.close();
        super.onDestroy();
    }

    private void consume(Intent intent) {
        String action = intent.getAction();
        boolean direct = intent.getComponent() != null
            && getClass().getName().equals(intent.getComponent().getClassName());
        if (direct && PASTE.equals(action)) {
            if (hasWindowFocus()) paste();
            else pasteWhenFocused = true;
            return;
        }
        if (direct && PICK.equals(action)) {
            chooseImages();
            return;
        }
        if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)) return;
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (text != null) append(text.toString());
        if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<CharSequence> batch = intent.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT);
            if (batch != null) for (CharSequence piece : batch) if (piece != null) append(piece.toString());
        }
        recognizeImages(uris(intent));
    }

    private void paste() {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        ClipData clip = clipboard.getPrimaryClip();
        boolean found = false;
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                CharSequence fragment = clip.getItemAt(i).getText();
                if (fragment != null && !fragment.toString().isBlank()) {
                    found = true;
                    append(fragment.toString());
                }
            }
        }
        if (!found) message("剪贴板里没有可导入的文字。请先在群里复制通知。");
    }

    private void append(String text) {
        String incoming = text.strip();
        String existing = source.getText().toString().strip();
        if (incoming.isEmpty() || existing.equals(incoming)) return;
        for (String part : existing.split("\\n\\n")) {
            if (part.equals(incoming)) return;
        }
        String combined = existing.isEmpty() ? incoming : existing + "\n\n" + incoming;
        if (combined.length() > MAX_TEXT) {
            message("原文过长，请删减后再追加。");
            return;
        }
        if (!parsedSource.isEmpty() && !rows.isEmpty()) preserveEdits();
        source.setText(combined);
        store.draft(combined);
        parse();
    }

    private void chooseImages() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(picker, PICK_REQUEST);
        } catch (android.content.ActivityNotFoundException unavailable) {
            message("无法打开图片选择器，可以在相册里用系统分享导入。");
        }
    }

    @Override protected void onActivityResult(int req, int result, Intent intent) {
        super.onActivityResult(req, result, intent);
        if (req == PICK_REQUEST && result == RESULT_OK && intent != null) recognizeImages(uris(intent));
    }

    @SuppressWarnings("deprecation")
    private List<Uri> uris(Intent intent) {
        LinkedHashSet<Uri> images = new LinkedHashSet<>();
        ClipData clips = intent.getClipData();
        if (clips != null) {
            for (int i = 0; i < clips.getItemCount(); i++) addUri(images, clips.getItemAt(i).getUri());
        }
        addUri(images, intent.getData());
        if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
            ArrayList<Uri> streams = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (streams != null) for (Uri uri : streams) addUri(images, uri);
        } else {
            addUri(images, intent.getParcelableExtra(Intent.EXTRA_STREAM));
        }
        return new ArrayList<>(images);
    }

    private static void addUri(LinkedHashSet<Uri> images, Uri uri) {
        if (uri != null && "content".equals(uri.getScheme())) images.add(uri);
    }

    private void recognizeImages(List<Uri> images) {
        if (images.isEmpty()) return;
        if (ocr == null) ocr = new ScreenshotOcr(this);
        imageJobs++;
        updateSave();
        message("正在本机识别 " + images.size() + " 张截图…");
        ocr.read(images, (words, missed) -> runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            imageJobs--;
            append(words);
            updateSave();
            if (missed > 0) message(missed + " 张截图没有识别到文字。可以重新选图或手动补充。");
            else message(imageJobs == 0 ? "截图文字已加入原文，请核对日期和时间。" : "还有截图正在识别…");
        }));
    }

    private void recognizeManually() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(source.getWindowToken(), 0);
        ui.body.requestFocus();
        preserveEdits();
        parse();
        status.setVisibility(View.GONE);
    }

    private void parse() {
        List<NoticeParser.Item> items = NoticeParser.parse(source.getText().toString(), LocalDate.now(), store.firstTeachingMonday());
        for (int i = 0; i < Math.min(items.size(), rows.size()); i++) {
            Row old = rows.get(i);
            NoticeParser.Item fresh = items.get(i);
            if (!old.raw.equals(fresh.source) && !fresh.source.startsWith(old.raw + "\n")) continue;
            if (!old.titleValue.equals(old.initialTitle)) fresh.title = old.titleValue;
            if (!old.placeValue.equals(old.initialPlace)) fresh.place = old.placeValue;
            if (fresh.date.equals(old.initialDate) || (fresh.source.equals(old.raw) && !old.date.equals(old.initialDate))) {
                fresh.date = old.date;
            }
            if (fresh.time.equals(old.initialTime)) fresh.time = old.time;
            if (old.kindValue != old.initialKind) fresh.kind = old.kindValue;
        }
        parsedSource = source.getText().toString();
        rows.clear();
        cards.removeAllViews();
        for (NoticeParser.Item item : items) render(item);
        if (items.isEmpty()) {
            String hint = parsedSource.isBlank() ? "导入群通知后，可在这里核对事项和时间。"
                : "这段文字里没识别到日程。可以追加通知正文，或在原文中补写事项和时间。";
            ui.add(cards, ui.text(hint, 14, Ui.MUTED, false), 10);
        }
        updateSave();
    }

    private void updateSave() {
        boolean enabled = imageJobs == 0 && !rows.isEmpty();
        saveButton.setAlpha(enabled ? 1f : .5f);
        saveButton.setEnabled(enabled);
    }

    private void preserveEdits() {
        for (Row row : rows) {
            row.titleValue = row.title.getText().toString().strip();
            row.placeValue = row.place.getText().toString().strip();
            row.kindValue = row.kind.getSelectedItemPosition();
        }
    }

    private void confirmClear() {
        new AlertDialog.Builder(this).setTitle("清空这份导入草稿？")
            .setNegativeButton("取消", null).setPositiveButton("清空", (d, w) -> {
                if (imageJobs != 0) {
                    message("请等截图识别完成。");
                    return;
                }
                source.setText("");
                store.draft("");
                parse();
                status.setVisibility(View.GONE);
            }).show();
    }

    private void render(NoticeParser.Item item) {
        Row row = new Row();
        row.raw = item.source;
        row.date = row.initialDate = item.date;
        row.time = row.initialTime = item.time;
        row.titleValue = row.initialTitle = item.title;
        row.placeValue = row.initialPlace = item.place;
        row.kindValue = row.initialKind = item.kind;
        row.card = ui.card();
        row.title = edit("事项名称", item.title, false);
        ui.add(row.card, row.title, 0);

        row.kind = new Spinner(this);
        row.kind.setContentDescription("事项类型");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, NoticeParser.KINDS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        row.kind.setAdapter(adapter);
        row.kind.setSelection(item.kind);
        row.kind.setMinimumHeight(ui.dp(42));
        ui.add(row.card, row.kind, 3);

        LinearLayout dates = ui.row(row.card, 4);
        row.dateButton = ui.button(row.date.isEmpty() ? "日期待定" : row.date, false, () -> chooseDate(row));
        row.timeButton = ui.button(row.time.isEmpty() ? "时间待定" : row.time, false, () -> chooseTime(row));
        ui.weight(dates, row.dateButton, 0);
        ui.weight(dates, row.timeButton, 6);
        if (item.teachingWeek > 0) {
            LocalDate monday = store.firstTeachingMonday();
            String weekday = item.teachingDay == 0 ? " · 星期待定" : " · 周" + "一二三四五六日".charAt(item.teachingDay - 1);
            String description = "第 " + item.teachingWeek + " 周" + weekday;
            if (row.date.isEmpty() && monday == null) {
                ui.add(row.card, ui.text(description + " · 请先设置教学周起点", 12, Ui.WARNING, false), 5);
                ui.add(row.card, ui.button("设置第 1 周周一", false, () -> TeachingWeekSettings.show(this, store, () -> {
                    preserveEdits();
                    parse();
                })), 6);
            } else {
                String detail = monday == null || item.teachingDay == 0 ? description
                    : description + " · 第 1 周周一 " + monday;
                ui.add(row.card, ui.text(detail, 12, Ui.MUTED, false), 5);
            }
        }
        if (item.relative || item.check) {
            String hint = item.check ? "安排有变动或仍待确认，请核对依据。" : "日期按今天换算，请核对原通知。";
            ui.add(row.card, ui.text(hint, 12, Ui.WARNING, false), 5);
        }
        row.place = edit("地点或提交平台", item.place, false);
        ui.add(row.card, row.place, 6);
        LinearLayout more = ui.row(row.card, 6);
        ui.weight(more, ui.button("查看依据", false, () -> new AlertDialog.Builder(this)
            .setTitle("相关原文").setMessage(row.raw).setPositiveButton("关闭", null).show()), 0);
        ui.weight(more, ui.button("移除此项", false, () -> {
            rows.remove(row);
            cards.removeView(row.card);
            updateSave();
        }), 6);
        rows.add(row);
        ui.add(cards, row.card, 8);
    }

    private void chooseDate(Row row) {
        LocalDate date = row.date.isEmpty() ? LocalDate.now() : LocalDate.parse(row.date);
        DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, day) -> {
            row.date = LocalDate.of(year, month + 1, day).toString();
            row.dateButton.setText(row.date);
        }, date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
        picker.setButton(AlertDialog.BUTTON_NEUTRAL, "待定", (d, w) -> {
            row.date = "";
            row.dateButton.setText("日期待定");
        });
        picker.show();
    }

    private void chooseTime(Row row) {
        LocalTime time = row.time.isEmpty() ? LocalTime.of(12, 0) : LocalTime.parse(row.time);
        TimePickerDialog picker = new TimePickerDialog(this, (view, hour, min) -> {
            row.time = LocalTime.of(hour, min).format(HH_MM);
            row.timeButton.setText(row.time);
        }, time.getHour(), time.getMinute(), true);
        picker.setButton(AlertDialog.BUTTON_NEUTRAL, "待定", (d, w) -> {
            row.time = "";
            row.timeButton.setText("时间待定");
        });
        picker.show();
    }

    private EditText edit(String hint, String value, boolean multiline) {
        EditText field = new EditText(this);
        field.setTextSize(15);
        field.setTextColor(Ui.INK);
        field.setHintTextColor(Ui.MUTED);
        field.setHint(hint);
        field.setSingleLine(!multiline);
        field.setInputType(InputType.TYPE_CLASS_TEXT | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        field.setGravity(multiline ? Gravity.TOP : Gravity.CENTER_VERTICAL);
        field.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
        field.setBackground(ui.shape(0xfffbfcff, 9, Ui.LINE));
        field.setText(value);
        return field;
    }

    private void save() {
        if (!parsedSource.equals(source.getText().toString())) {
            preserveEdits();
            parse();
            message("已按修改后的原文更新，请确认后保存。");
            return;
        }
        List<NoticeParser.Item> items = new ArrayList<>();
        for (Row row : rows) {
            String title = row.title.getText().toString().strip();
            if (title.isEmpty()) {
                row.title.setError("请输入事项名称");
                row.title.requestFocus();
                return;
            }
            NoticeParser.Item item = new NoticeParser.Item();
            item.title = title;
            item.date = row.date;
            item.time = row.time;
            item.kind = row.kind.getSelectedItemPosition();
            item.place = row.place.getText().toString().strip();
            item.source = row.raw;
            items.add(item);
        }
        if (!store.add(items)) {
            message("保存失败，请重试。");
            return;
        }
        completed = true;
        ScheduleReminder.refresh(this);
        Toast.makeText(this, "已保存到学习日程", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void message(String value) {
        status.setText(value);
        status.setVisibility(View.VISIBLE);
        if (!value.isBlank()) Toast.makeText(this, value, Toast.LENGTH_SHORT).show();
    }

    private static final class Row {
        LinearLayout card;
        EditText title, place;
        Spinner kind;
        TextView dateButton, timeButton;
        String raw, date, time, initialDate, initialTime, titleValue, placeValue, initialTitle, initialPlace;
        int initialKind, kindValue;
    }
}
