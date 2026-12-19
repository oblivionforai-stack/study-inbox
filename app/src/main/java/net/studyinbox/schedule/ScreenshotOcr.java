package net.studyinbox.schedule;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.net.Uri;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

final class ScreenshotOcr {
    interface Result {
        void ready(String text, int unreadable);
    }

    private final Context context;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextRecognizer recognizer;

    ScreenshotOcr(Context context) {
        this.context = context.getApplicationContext();
    }

    void read(List<Uri> images, Result result) {
        worker.execute(() -> {
            List<String> pages = new ArrayList<>();
            int missed = 0;
            for (Uri image : images) {
                try {
                    String words = readImage(image);
                    if (words.isBlank()) missed++;
                    else pages.add(words);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception | LinkageError unreadable) {
                    android.util.Log.w("StudyInboxOcr", "Could not recognize a screenshot", unreadable);
                    missed++;
                }
            }
            result.ready(String.join("\n\n", pages), missed);
        });
    }

    @SuppressWarnings("deprecation")
    private String readImage(Uri uri) throws Exception {
        if (recognizer == null) {
            recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
        }
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Missing image stream");
            BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(input, false);
            if (decoder == null) throw new IOException("Unsupported image format");
            try {
                int width = decoder.getWidth(), height = decoder.getHeight();
                if (width <= 0 || height <= 0 || height > 120000 || width > 20000) {
                    throw new IOException("Unsupported image dimensions");
                }
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                options.inSampleSize = 1;
                while ((long) width / options.inSampleSize > 1600) options.inSampleSize *= 2;

                int stripe = 1800 * options.inSampleSize;
                int overlap = 104 * options.inSampleSize;
                List<String> lines = new ArrayList<>();
                for (int top = 0; top < height; top += stripe - overlap) {
                    int bottom = Math.min(height, top + stripe);
                    Bitmap bitmap = decoder.decodeRegion(new Rect(0, top, width, bottom), options);
                    if (bitmap == null) throw new IOException("Unable to decode screenshot region");
                    var task = recognizer.process(InputImage.fromBitmap(bitmap, 0));
                    String text;
                    try {
                        text = Tasks.await(task, 45, TimeUnit.SECONDS).getText();
                    } finally {
                        if (task.isComplete()) bitmap.recycle();
                        else task.addOnCompleteListener(done -> bitmap.recycle());
                    }
                    merge(lines, text);
                    if (bottom == height) break;
                }
                return String.join("\n", lines);
            } finally {
                decoder.recycle();
            }
        }
    }

    private static void merge(List<String> lines, String text) {
        List<String> next = new ArrayList<>();
        for (String line : text.split("\\R")) {
            if (!line.isBlank()) next.add(line.strip());
        }
        int max = Math.min(10, Math.min(lines.size(), next.size()));
        int duplicate = 0;
        for (int size = max; size > 0; size--) {
            if (lines.subList(lines.size() - size, lines.size()).equals(next.subList(0, size))) {
                duplicate = size;
                break;
            }
        }
        lines.addAll(next.subList(duplicate, next.size()));
    }

    void close() {
        worker.execute(() -> {
            if (recognizer != null) recognizer.close();
        });
        worker.shutdown();
    }
}
