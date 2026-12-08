package dev.paciocs.tratto;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentSender;
import android.net.Uri;
import android.widget.Toast;

import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult;

import java.util.ArrayList;
import java.util.List;

/** Scanner di documenti di Google Play services (ML Kit). Il risultato arriva in onActivityResult. */
public final class DocScanner {
    private DocScanner() {}

    private static final String UNAVAILABLE = "Scanner non disponibile su questo dispositivo";

    /** Avvia lo scanner; il risultato arriva in a.onActivityResult(requestCode, RESULT_OK, data). */
    public static void start(Activity a, int requestCode) {
        GmsDocumentScannerOptions options;
        try {
            options = new GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(50)
                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                            GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build();
            GmsDocumentScanning.getClient(options).getStartScanIntent(a)
                    .addOnSuccessListener(a, sender -> {
                        try {
                            a.startIntentSenderForResult(sender, requestCode, null, 0, 0, 0);
                        } catch (IntentSender.SendIntentException | RuntimeException e) {
                            fail(a);
                        }
                    })
                    .addOnFailureListener(a, e -> fail(a));
        } catch (Throwable t) {
            fail(a);
        }
    }

    private static void fail(Activity a) {
        if (a.isFinishing() || a.isDestroyed()) return;
        Toast.makeText(a, UNAVAILABLE, Toast.LENGTH_LONG).show();
    }

    /** URI del PDF prodotto dallo scanner, oppure null. */
    public static Uri pdfFromResult(Intent data) {
        GmsDocumentScanningResult r = result(data);
        if (r == null || r.getPdf() == null) return null;
        return r.getPdf().getUri();
    }

    /** URI delle immagini JPEG delle pagine (in ordine), eventualmente vuota. */
    public static List<Uri> pagesFromResult(Intent data) {
        ArrayList<Uri> out = new ArrayList<>();
        GmsDocumentScanningResult r = result(data);
        if (r == null || r.getPages() == null) return out;
        for (GmsDocumentScanningResult.Page p : r.getPages()) {
            if (p != null && p.getImageUri() != null) out.add(p.getImageUri());
        }
        return out;
    }

    private static GmsDocumentScanningResult result(Intent data) {
        if (data == null) return null;
        try {
            return GmsDocumentScanningResult.fromActivityResultIntent(data);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
