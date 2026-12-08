package lk.callmate.community;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;
import android.util.Base64;
import android.util.Xml;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.*;

final class CallInputs {
    private static final int CONTACT = 311, IMAGE = 312, DOCUMENT = 313;
    private static final int LIMIT = 4 * 1024 * 1024;
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    static void contacts(ModernActivity a) {
        if (a.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            new ContactPicker(a,java.util.Collections.emptyList(),false);
            return;
        }
        a.io.execute(() -> {
            java.util.ArrayList<String> rows = new java.util.ArrayList<>();
            try (Cursor c = a.getContentResolver().query(Phone.CONTENT_URI,
                    new String[]{Phone.DISPLAY_NAME, Phone.NUMBER, Phone.NORMALIZED_NUMBER}, null, null, Phone.DISPLAY_NAME+" COLLATE LOCALIZED ASC")) {
                while (c != null && c.moveToNext()) {
                    String number = c.getString(2);
                    if (number == null || !number.startsWith("+")) number=c.getString(1);
                    if (number!=null) rows.add((c.getString(0)==null?"":c.getString(0))+"\n"+number);
                }
            } catch (RuntimeException e) { a.runOnUiThread(()->systemContacts(a)); return; }
            a.runOnUiThread(()->{
                if (a.isFinishing() || a.isDestroyed()) return;
                new ContactPicker(a,new java.util.ArrayList<>(new java.util.LinkedHashSet<>(rows)),true);
            });
        });
    }

    static void systemContacts(ModernActivity a) {
        open(a,new Intent(Intent.ACTION_PICK,Phone.CONTENT_URI),CONTACT);
    }

    static void selectNumber(ModernActivity a,String raw) {
        TelephonyManager tm=(TelephonyManager)a.getSystemService(Activity.TELEPHONY_SERVICE);
        String country=tm==null?"":tm.getSimCountryIso();
        String normalized=PhoneNumberUtils.formatNumberToE164(raw,country==null?"":country.toUpperCase(Locale.ROOT));
        a.draftNumber=normalized==null?raw:normalized;
        if(a.currentNumber!=null)a.currentNumber.setText(a.draftNumber);
    }

    static void file(ModernActivity a, boolean image) {
        if (image) {
            try {
                a.startActivityForResult(new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
                        .setType("image/*"), IMAGE);
                return;
            } catch (ActivityNotFoundException unavailable) {
                open(a, new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                        .addCategory(Intent.CATEGORY_OPENABLE), IMAGE);
                return;
            }
        }
        Intent documents = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        documents.setType("*/*");
        documents.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain","application/pdf",DOCX});
        documents.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                android.provider.DocumentsContract.buildDocumentUri(
                        "com.android.externalstorage.documents", "primary:Documents"));
        open(a, documents, DOCUMENT);
    }

    private static void open(ModernActivity a, Intent i, int code) {
        try { a.startActivityForResult(i, code); }
        catch (ActivityNotFoundException e) { a.toast("No suitable picker is installed."); }
    }

    static boolean result(ModernActivity a, int code, int status, Intent data) {
        if (code != CONTACT && code != IMAGE && code != DOCUMENT) return false;
        if (status != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) return true;
        if (code == CONTACT) {
            try (Cursor c = a.getContentResolver().query(uri, new String[]{Phone.NUMBER,Phone.NORMALIZED_NUMBER}, null,null,null)) {
                if (c == null || !c.moveToFirst()) throw new IOException();
                String number=c.getString(1);
                selectNumber(a,number==null?c.getString(0):number);
            } catch (Exception e) { a.toast("Could not read this contact. Enter the number instead."); }
            return true;
        }
        String mime = a.getContentResolver().getType(uri);
        if (code == IMAGE && !("image/jpeg".equals(mime) || "image/png".equals(mime)
                || "image/webp".equals(mime))) {
            a.toast("Choose a JPG, PNG or WebP photo.");
            return true;
        }
        if ("text/plain".equals(mime) || DOCX.equals(mime)) {
            read(a, uri, mime);
        } else if (!a.configured()) {
            a.toast("Connect in Settings to read images and PDFs. Text and Word files work offline.");
        } else {
            new AlertDialog.Builder(a).setTitle("Use file for call instructions?")
                .setMessage("Send this file to your Call Mate server and Google Gemini to extract a note. You can edit the note before calling.")
                .setNegativeButton("Cancel",null).setPositiveButton("Read file",(d,w)->read(a,uri,mime)).show();
        }
        return true;
    }

    private static void read(ModernActivity a, Uri uri, String mime) {
        a.io.execute(()->{
            try {
                byte[] bytes;
                try (InputStream in = a.getContentResolver().openInputStream(uri)) { bytes = limited(in); }
                if ("text/plain".equals(mime) || DOCX.equals(mime)) {
                    String note = DOCX.equals(mime) ? wordText(bytes) : new String(bytes,StandardCharsets.UTF_8);
                    a.runOnUiThread(()->review(a,note));
                } else {
                    JSONObject body = new JSONObject().put("mime",mime).put("data",Base64.encodeToString(bytes,Base64.NO_WRAP));
                    a.runOnUiThread(()->a.request("POST","/api/input/describe",body,r->review(a,r.optString("note"))));
                }
            } catch (Exception e) { a.runOnUiThread(()->a.toast("Could not read file. Choose a readable file up to 4 MB.")); }
        });
    }

    private static byte[] limited(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int count;
        while ((count=in.read(buf)) != -1) {
            if (out.size()+count > LIMIT) throw new IOException("File too large");
            out.write(buf,0,count);
        }
        return out.toByteArray();
    }

    private static String wordText(byte[] bytes) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry=zip.getNextEntry()) != null) {
                if (!entry.getName().equals("word/document.xml")) continue;
                XmlPullParser xml = Xml.newPullParser();
                xml.setInput(new ByteArrayInputStream(limited(zip)),null);
                StringBuilder text = new StringBuilder();
                while (xml.next()!=XmlPullParser.END_DOCUMENT) {
                    if (xml.getEventType()==XmlPullParser.START_TAG && "t".equals(xml.getName())) text.append(xml.nextText()).append(' ');
                }
                return text.toString();
            }
        }
        throw new IOException("Missing document");
    }

    private static void review(ModernActivity a,String note) {
        if (a.isFinishing() || a.isDestroyed()) return;
        String text=note.trim();
        if (text.isEmpty()) { a.toast("No readable text found."); return; }
        android.widget.EditText field=new android.widget.EditText(a);
        field.setMinLines(3);field.setMaxLines(8);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        field.setText(text.substring(0,Math.min(500,text.length())));
        new AlertDialog.Builder(a).setTitle("Review imported text").setView(field)
            .setMessage(text.length()>500 ? "First 500 characters. Edit the details to use." : "Edit the details to add to your call.")
            .setNegativeButton("Cancel",null).setPositiveButton("Add to instructions",(d,w)->{
                a.capture();
                a.draftGoal=(a.draftGoal+"\n"+field.getText().toString().trim()).trim();
                if(a.currentGoal!=null)a.currentGoal.setText(a.draftGoal);
            }).show();
    }
}
