package com.daftar151.app;

import android.Manifest;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.BridgeActivity;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends BridgeActivity {
    private static final int REQ_WRITE_STORAGE = 1001;
    private boolean isPrinting = false;

    private String pendingBase64;
    private String pendingFilename;
    private String pendingMime;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView webView = getBridge().getWebView();
        webView.addJavascriptInterface(new AndroidExportBridge(webView), "AndroidBridge");
    }

    @Override
    public void onResume() {
        super.onResume();
        if (isPrinting) {
            isPrinting = false;
            WebView webView = getBridge().getWebView();
            if (webView != null) {
                webView.post(() -> webView.evaluateJavascript(
                    "if (window.__cleanupPrintSheet) window.__cleanupPrintSheet();", null
                ));
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_WRITE_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (pendingBase64 != null && pendingFilename != null) {
                    writeBytesToDownloads(pendingBase64, pendingFilename, pendingMime);
                }
            } else {
                Toast.makeText(this, "يلزم السماح بالوصول للتخزين لحفظ الملف", Toast.LENGTH_LONG).show();
            }
            pendingBase64 = null;
            pendingFilename = null;
            pendingMime = null;
        }
    }

    private boolean writeBytesToDownloads(String base64Data, String rawFilename, String mimeType) {
        String filename = rawFilename.replaceAll("[\\\\/:*?\"<>|]", "_");
        try {
            byte[] bytes = Base64.decode(base64Data, Base64.DEFAULT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                values.put(MediaStore.Downloads.MIME_TYPE, mimeType != null ? mimeType : "application/octet-stream");
                values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                values.put(MediaStore.Downloads.IS_PENDING, 1);

                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri == null) {
                    throw new Exception("تعذّر إنشاء الملف في مجلد Downloads");
                }
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new Exception("تعذّر فتح مسار الكتابة");
                    out.write(bytes);
                    out.flush();
                }
                values.clear();
                values.put(MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(uri, values, null, null);
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new Exception("تعذّر إنشاء مجلد Downloads");
                }
                File outFile = new File(dir, filename);
                try (FileOutputStream out = new FileOutputStream(outFile)) {
                    out.write(bytes);
                    out.flush();
                }
            }
            runOnUiThread(() -> Toast.makeText(this, "تم الحفظ في Downloads: " + filename, Toast.LENGTH_LONG).show());
            return true;
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(this, "فشل حفظ الملف: " + e.getMessage(), Toast.LENGTH_LONG).show());
            return false;
        }
    }

    public class AndroidExportBridge {
        private final WebView webView;

        AndroidExportBridge(WebView webView) {
            this.webView = webView;
        }

        @JavascriptInterface
        public boolean saveFile(String base64Data, String filename, String mimeType) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                int perm = ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.WRITE_EXTERNAL_STORAGE);
                if (perm != PackageManager.PERMISSION_GRANTED) {
                    pendingBase64 = base64Data;
                    pendingFilename = filename;
                    pendingMime = mimeType;
                    ActivityCompat.requestPermissions(
                        MainActivity.this,
                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                        REQ_WRITE_STORAGE
                    );
                    return true;
                }
            }
            return writeBytesToDownloads(base64Data, filename, mimeType);
        }

        @JavascriptInterface
        public void printPage(String jobName) {
            webView.post(() -> {
                PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                if (pm == null) {
                    Toast.makeText(MainActivity.this, "خدمة الطباعة غير متاحة على هذا الجهاز", Toast.LENGTH_LONG).show();
                    return;
                }
                isPrinting = true;
                String safeJob = (jobName == null || jobName.trim().isEmpty()) ? "تقرير المعلم" : jobName.trim();
                PrintDocumentAdapter adapter = webView.createPrintDocumentAdapter(safeJob);
                PrintAttributes attrs = new PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4.asLandscape())
                    .build();
                pm.print(safeJob, adapter, attrs);
            });
        }
    }
}