package io.github.isaacbentura.coffretaseur;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Bitmap;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.Cipher;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Affiche l'interface (assets/index.html) et exécute ses demandes : coffre, empreinte, import, partage. */
public class MainActivity extends Activity {
    private static final int PICK = 1, EXPORT = 2, RESTORE = 3, COPY = 4, SCAN = 5;
    private static final long MAX_DOC = 200L << 20;
    private static final long GRACE = 5 * 60_000;    // le temps de choisir un fichier ou de partager
    private static final long IDLE = 5 * 60_000;     // sans toucher l'écran

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    /** La lecture du texte prend du temps : elle ne doit pas bloquer l'écran. */
    private final ExecutorService slow = Executors.newSingleThreadExecutor();
    private final Runnable lockNow = this::timeout;
    private Device device;
    private Vault vault;
    private WebView web;
    private FrameLayout root;

    /** Change à chaque verrouillage : une réponse préparée avant n'arrive jamais à l'écran. */
    private volatile int epoch;
    private boolean external;
    private long deadline;
    private int waiting;
    private String copyId;
    private CancellationSignal bioCancel;

    // Utilisés seulement par le fil de travail.
    private Vault staged;
    private Viewer viewer;
    private String newRecovery;
    private boolean recovered;
    private final List<Uri> pending = new ArrayList<>();

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { lock(); }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Ni capture d'écran, ni aperçu dans les applications récentes.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (Build.VERSION.SDK_INT >= 31) getWindow().setHideOverlayWindows(true);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        device = new Device(this);
        vault = new Vault(new File(getFilesDir(), "coffre"), device);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(root);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        ScanActivity.onLeave = this::leave;
        receive(getIntent());
        showWeb();
    }

    private void showWeb() {
        root.removeAllViews();
        if (web != null) web.destroy();
        web = new WebView(this) {
            @Override
            public InputConnection onCreateInputConnection(EditorInfo info) {
                InputConnection c = super.onCreateInputConnection(info);
                info.imeOptions |= EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
                return c;
            }
        };
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setTextZoom(100);
        web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        web.setFilterTouchesWhenObscured(true);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.addJavascriptInterface(new Bridge(epoch), "Android");
        root.addView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    // --- Verrouillage ---

    /** Oublie la clé et recrée la page : plus aucun document ne reste affiché ni en mémoire de la page. */
    private void lock() {
        main.removeCallbacks(lockNow);
        deadline = 0;
        if (!vault.isOpen()) return;
        epoch++;
        vault.lock();
        work.execute(() -> {
            vault.lock();
            closeViewer();
            Scan.clear();
            recovered = false;
            newRecovery = null;
        });
        if (!isDestroyed()) showWeb();
    }

    private void timeout() {
        long idle = ScanActivity.idle();
        if (idle >= 0 && idle < GRACE) lockAfter(GRACE - idle); else lock();
    }

    /** L'utilisateur a quitté l'application. */
    private void leave() {
        external = false;
        if (!vault.isOpen()) return;
        long delay = device.prefs.getInt("delai", 0) * 1000L;
        if (delay == 0) lock(); else lockAfter(delay);
    }

    private void lockAfter(long ms) {
        main.removeCallbacks(lockNow);
        deadline = SystemClock.elapsedRealtime() + ms;
        main.postDelayed(lockNow, ms);
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        if (vault.isOpen()) lockAfter(IDLE);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!external) leave();
        else if (vault.isOpen()) lockAfter(GRACE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (deadline != 0 && SystemClock.elapsedRealtime() >= deadline) lock();
        else if (vault.isOpen()) lockAfter(IDLE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        external = false;
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(screenOff);
        main.removeCallbacks(lockNow);
        vault.lock();
        work.execute(this::closeViewer);
        work.shutdown();
        slow.shutdown();
        ScanActivity.onLeave = null;
        web.destroy();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.onBack?onBack():false", handled -> {
            if (!"true".equals(handled)) finish();
        });
    }

    // --- Documents envoyés par une autre application ---

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        receive(intent);
    }

    private void receive(Intent in) {
        if (in == null) return;
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(in.getAction())) {
            uris.add(in.getParcelableExtra(Intent.EXTRA_STREAM));
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(in.getAction())) {
            List<Uri> many = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (many != null) uris.addAll(many);
        }
        if (uris.isEmpty()) return;
        setIntent(new Intent());
        keep(uris);
        work.execute(() -> main.post(() -> web.evaluateJavascript("window.onPending&&onPending()", null)));
    }

    /** Une autre application ne doit pas pouvoir nous faire ouvrir nos propres fichiers. */
    private void keep(List<Uri> uris) {
        List<Uri> good = new ArrayList<>();
        for (Uri u : uris) {
            if (u != null && "content".equals(u.getScheme())
                    && !(getPackageName() + ".share").equals(u.getAuthority())) good.add(u);
        }
        work.execute(() -> {
            pending.clear();
            pending.addAll(good);
        });
    }

    private JSONArray describe() throws JSONException {
        JSONArray out = new JSONArray();
        for (Uri u : pending) {
            String name = "document";
            long size = -1;
            int flags = 0;
            try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    int s = c.getColumnIndex(OpenableColumns.SIZE);
                    int f = c.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS);
                    if (n >= 0 && c.getString(n) != null) name = c.getString(n);
                    if (s >= 0 && !c.isNull(s)) size = c.getLong(s);
                    if (f >= 0) flags = c.getInt(f);
                }
            } catch (RuntimeException ignored) {
                // Certaines applications ne décrivent pas leurs fichiers.
            }
            boolean deletable = DocumentsContract.isDocumentUri(this, u)
                    && (flags & DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0;
            out.put(new JSONObject().put("name", name).put("size", size).put("deletable", deletable));
        }
        return out;
    }

    // --- Dialogue avec la page ---

    private static final class Refused extends Exception {
        final JSONObject reply;
        Refused(String why) throws JSONException { reply = new JSONObject().put("ok", false).put("why", why); }
    }

    private static JSONObject ok() throws JSONException { return new JSONObject().put("ok", true); }

    private static JSONObject no(String why) {
        try {
            return new JSONObject().put("ok", false).put("why", why);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void reply(int at, int id, JSONObject r) {
        main.post(() -> {
            if (at == epoch && !isDestroyed()) web.evaluateJavascript("onReply(" + id + "," + r + ")", null);
        });
    }

    private final class Bridge {
        private final int born;
        Bridge(int born) { this.born = born; }

        @JavascriptInterface
        public void call(int id, String method, String args) {
            if (born != epoch) return;
            (method.equals("read") || method.equals("bundle") ? slow : work).execute(() -> {
                if (born != epoch) return;
                JSONObject r;
                try {
                    r = run(born, id, method, new JSONObject(args));
                } catch (Refused e) {
                    r = e.reply;
                } catch (Blob.TooBig e) {
                    r = no("big");
                } catch (Exception | OutOfMemoryError e) {
                    r = no(vault.isOpen() ? "error" : "locked");
                }
                if (r != null) reply(born, id, r);
            });
        }
    }

    /** Renvoie null quand la réponse viendra plus tard (empreinte, choix d'un fichier). */
    private JSONObject run(int at, int id, String method, JSONObject a) throws Exception {
        switch (method) {
            case "boot":
                return ok().put("exists", vault.exists()).put("open", vault.isOpen())
                        .put("bio", device.bioAvailable()).put("bioOn", device.bioOn())
                        .put("wait", device.waitSeconds()).put("delay", device.prefs.getInt("delai", 0))
                        .put("pending", pending.size());
            // Création : rien n'est écrit tant que la clé de secours n'a pas été notée et vérifiée.
            case "prepare":
                newRecovery = Crypto.newRecoveryKey();
                return ok().put("key", newRecovery);
            case "create":
                goodCode(a.getString("code"));
                vault.create(a.getString("code"), newRecovery, a.getString("index"));
                newRecovery = null;
                device.bioOff();
                device.clearTries();
                return opened(at);
            case "unlock":
                check(a.getString("code"), vault);
                recovered = false;
                return opened(at);
            case "recover":
                if (!vault.unlockWithRecovery(a.getString("key"))) return no("key");
                recovered = true;
                return opened(at);
            case "resetCode":
                if (!recovered) return no("locked");
                goodCode(a.getString("code"));
                vault.setCode(a.getString("code"));
                recovered = false;
                device.clearTries();
                return ok();
            case "changeCode":
                open();
                goodCode(a.getString("code"));
                check(a.getString("current"), new Vault(vault.dir, device));
                vault.setCode(a.getString("code"));
                return ok();
            case "checkCode":
                open();
                check(a.getString("code"), new Vault(vault.dir, device));
                return ok();
            case "newRecovery":
                open();
                check(a.getString("code"), new Vault(vault.dir, device));
                newRecovery = Crypto.newRecoveryKey();
                return ok().put("key", newRecovery);
            case "keepRecovery":
                open();
                vault.setRecovery(newRecovery);
                newRecovery = null;
                return ok();
            case "lock":
                main.post(this::lock);
                return null;
            case "delay":
                open();
                device.prefs.edit().putInt("delai", a.getInt("seconds")).apply();
                return ok();
            case "bioOn":
                open();
                askBio(at, id, device.bioEncryptor(), c -> {
                    device.bioSave(c, vault.exportKey());
                    return ok();
                });
                return null;
            case "bioOff":
                open();
                device.bioOff();
                return ok();
            case "bioUnlock":
                Cipher c;
                try {
                    c = device.bioDecryptor();
                } catch (Exception e) { // les empreintes du téléphone ont changé
                    device.bioOff();
                    return no("bioChanged");
                }
                askBio(at, id, c, done -> {
                    if (!vault.unlockWithKey(device.bioOpen(done))) return no("error");
                    device.clearTries();
                    recovered = false;
                    return opened(at);
                });
                return null;

            case "index": {
                open();
                String json = vault.readIndex();
                JSONArray docs = new JSONObject(json).getJSONArray("docs");
                Set<String> ids = new HashSet<>();
                for (int i = 0; i < docs.length(); i++) ids.add(docs.getJSONObject(i).getString("id"));
                vault.clean(ids, 15 * 60_000); // un partage peut être encore en cours de lecture
                return ok().put("index", json);
            }
            case "saveIndex":
                open();
                new JSONObject(a.getString("index")).getJSONArray("docs");
                vault.writeIndex(a.getString("index"));
                return ok();

            case "pick":
                launch(id, PICK, new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true));
                return null;
            case "pending":
                return ok().put("files", describe());
            case "dropPending":
                pending.clear();
                return ok();
            case "import":
                open();
                return importOne(pending.get(a.getInt("i")));
            case "scan":
                open();
                if (!a.optBoolean("more")) Scan.clear();
                launch(id, SCAN, new Intent(this, ScanActivity.class));
                return null;
            case "scanInfo":
                open();
                return ok().put("count", Scan.copy().size());
            case "scanView": { // page redressée, ou photo d'origine avec ses coins
                open();
                Scan s = Scan.copy().get(a.getInt("i"));
                if (a.optBoolean("raw")) {
                    JSONArray q = new JSONArray();
                    for (float f : s.corners) q.put(f);
                    return ok().put("jpeg", b64(s.original())).put("corners", q);
                }
                Bitmap b = s.flat(1500);
                return ok().put("jpeg", b64(Scan.jpeg(b, 85))).put("clean", s.clean);
            }
            case "scanEdit": {
                open();
                Scan s = Scan.copy().get(a.getInt("i"));
                if (a.has("corners")) {
                    float[] q = new float[8];
                    for (int i = 0; i < 8; i++) q[i] = (float) Math.max(0, Math.min(1, a.getJSONArray("corners").getDouble(i)));
                    if (!Imaging.convex(q)) return no("corners");
                    s.corners = q;
                }
                if (a.optBoolean("turn")) s.turn();
                if (a.has("clean")) s.clean = a.getBoolean("clean");
                if (a.optBoolean("remove")) synchronized (Scan.PAGES) { Scan.PAGES.remove(s); }
                return ok();
            }
            case "scanStore": {
                open();
                String doc = Vault.newId();
                long size = vault.write(doc, new ByteArrayInputStream(Scan.pdf()), MAX_DOC);
                JSONObject r = finishImport(doc, size, "application/pdf");
                Scan.clear();
                return r;
            }
            case "scanDrop":
                Scan.clear();
                return ok();
            case "read":
                open();
                return ok().put("text", readText(a.getString("id"), a.getString("mime")));
            case "texts": {
                open();
                JSONObject all = new JSONObject();
                JSONArray ids = a.getJSONArray("ids");
                for (int i = 0; i < ids.length(); i++) {
                    if (!vault.has(ids.getString(i) + ".t")) continue;
                    try (Blob.Reader r = vault.read(ids.getString(i) + ".t")) {
                        all.put(ids.getString(i), new String(r.bytes(), StandardCharsets.UTF_8));
                    }
                }
                return ok().put("texts", all);
            }
            case "bundlePage": {
                open();
                Viewer v = new Viewer(this, vault.read(a.getString("id")), a.getString("mime"));
                try {
                    if (v.pages() == 0) return no("page");
                    return ok().put("jpeg", b64(Scan.jpeg(Watermark.draw(v.bitmap(0, 1000), a.getString("mark")), 80)));
                } finally {
                    v.close();
                }
            }
            case "bundle":
                open();
                return bundle(a.getJSONArray("docs"), a.getString("mark"));
            case "reminders":
                open();
                ReminderJob.sync(this, a.getJSONArray("list"));
                return ok();
            case "askNotify":
                if (Build.VERSION.SDK_INT >= 33) {
                    main.post(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1));
                }
                return ok();
            case "deleteOriginal":
                try {
                    return DocumentsContract.deleteDocument(getContentResolver(), pending.get(a.getInt("i")))
                            ? ok() : no("error");
                } catch (FileNotFoundException | RuntimeException e) {
                    return no("error");
                }
            case "thumb":
                open();
                if (!vault.has(a.getString("id") + ".v")) return no("none");
                try (Blob.Reader r = vault.read(a.getString("id") + ".v")) { return ok().put("jpeg", b64(r.bytes())); }
            case "open":
                open();
                closeViewer();
                viewer = new Viewer(this, vault.read(a.getString("id")), a.getString("mime"));
                return ok().put("kind", viewer.kind).put("ratios", viewer.ratios);
            case "page":
                if (viewer == null) return no("closed");
                return ok().put("jpeg", b64(viewer.jpeg(a.getInt("n"), Math.min(2400, a.getInt("width")), 88)));
            case "close":
                closeViewer();
                return ok();
            case "delete":
                open();
                vault.delete(a.getString("id"));
                return ok();
            case "share":
            case "openWith":
                open();
                share(method.equals("share"), a);
                return ok();
            case "saveCopy":
                open();
                main.post(() -> copyId = a.optString("id"));
                launch(id, COPY, new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(a.getString("mime")).putExtra(Intent.EXTRA_TITLE, a.getString("name")));
                return null;

            case "export":
                open();
                launch(id, EXPORT, new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, a.getString("name")));
                return null;
            case "restorePick":
                if (vault.exists()) return no("error");
                launch(id, RESTORE, new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*"));
                return null;
            case "restoreOpen": {
                if (staged == null) return no("error");
                if (!staged.unlockWithRecovery(a.getString("key"))) return no("key");
                staged.verifyAll();
                JSONArray docs = new JSONObject(staged.readIndex()).getJSONArray("docs");
                for (int i = 0; i < docs.length(); i++) {
                    if (!staged.has(docs.getJSONObject(i).getString("id"))) return no("error");
                }
                return ok().put("count", docs.length());
            }
            case "restoreInstall":
                goodCode(a.getString("code"));
                staged.install(a.getString("code"), vault.dir);
                staged.lock();
                staged = null;
                device.bioOff();
                device.clearTries();
                check(a.getString("code"), vault);
                return opened(at);
            default:
                return no("error");
        }
    }

    private void open() throws Refused, JSONException {
        if (!vault.isOpen() || recovered) throw new Refused("locked");
    }

    private static void goodCode(String code) throws Refused, JSONException {
        if (!code.matches("[0-9]{6,12}")) throw new Refused("weak");
    }

    /** Ouvre « v » avec le code, en respectant la limite d'essais. */
    private void check(String code, Vault v) throws Exception {
        int wait = device.waitSeconds();
        if (wait == 0) {
            device.countTry();
            boolean good;
            try {
                good = v.unlock(code);
            } catch (Exception e) {
                throw new Refused("device"); // clé du téléphone perdue : il reste la clé de secours
            }
            if (good) {
                device.clearTries();
                if (v != vault) v.lock();
                return;
            }
            wait = device.waitSeconds();
        }
        Refused r = new Refused("code");
        r.reply.put("wait", wait).put("left", device.triesLeft());
        throw r;
    }

    private JSONObject opened(int at) throws JSONException {
        if (at != epoch) { // verrouillé pendant le calcul
            vault.lock();
            return no("locked");
        }
        main.post(() -> {
            if (getWindow().getDecorView().getWindowVisibility() == View.VISIBLE) lockAfter(IDLE);
            else lock();
        });
        return ok();
    }

    private static String b64(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP); }

    private void closeViewer() {
        if (viewer != null) viewer.close();
        viewer = null;
    }

    // --- Import ---

    private JSONObject importOne(Uri uri) throws Exception {
        String id = Vault.newId();
        long size;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return no("error");
            size = vault.write(id, in, MAX_DOC);
        }
        return finishImport(id, size, getContentResolver().getType(uri));
    }

    /** Relit le document chiffré et prépare son aperçu. */
    private JSONObject finishImport(String id, long size, String mime) throws Exception {
        int pages = 0;
        try {
            byte[] head = new byte[5];
            try (Blob.Reader r = vault.read(id)) {
                r.verify(); // relu en entier avant de proposer d'effacer l'original
                r.read(0, head, 0, 5);
            }
            if (new String(head, "ISO-8859-1").equals("%PDF-")) mime = "application/pdf";
            if (mime == null) mime = "application/octet-stream";
            Viewer v = new Viewer(this, vault.read(id), mime);
            try {
                pages = v.pages();
                if (pages > 0) vault.write(id + ".v", new ByteArrayInputStream(v.jpeg(0, 360, 80)), MAX_DOC);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                pages = 0; // pas d'aperçu, mais le document est bien rangé
            } finally {
                v.close();
            }
        } catch (Exception e) {
            vault.delete(id);
            throw e;
        }
        return ok().put("id", id).put("size", size).put("mime", mime).put("pages", pages);
    }

    // --- Dossier à envoyer ---

    /** Réunit les documents en un seul PDF, chiffré dans le coffre le temps du partage. */
    private JSONObject bundle(JSONArray docs, String mark) throws Exception {
        List<byte[]> images = new ArrayList<>();
        List<int[]> sizes = new ArrayList<>();
        for (int i = 0; i < docs.length(); i++) {
            JSONObject d = docs.getJSONObject(i);
            Viewer v = new Viewer(this, vault.read(d.getString("id")), d.getString("mime"));
            try {
                if (v.pages() == 0) return no("page").put("i", i);
                if (images.size() + v.pages() > 150) return no("long");
                for (int n = 0; n < v.pages(); n++) {
                    boolean wide = v.kind.equals("pdf") && v.ratios.getDouble(n) < 1;
                    Bitmap b = Watermark.draw(v.bitmap(n, wide ? 2100 : 1500), mark);
                    sizes.add(new int[]{b.getWidth(), b.getHeight()});
                    images.add(Scan.jpeg(b, 80));
                    b.recycle();
                }
            } finally {
                v.close();
            }
        }
        String id = Vault.newId();
        long size = vault.write(id, new ByteArrayInputStream(Imaging.pdf(images, sizes)), MAX_DOC);
        return ok().put("id", id).put("size", size).put("pages", images.size());
    }

    // --- Lecture du texte, sur le téléphone ---

    private String readText(String id, String mime) throws Exception {
        StringBuilder out = new StringBuilder();
        Viewer v = new Viewer(this, vault.read(id), mime);
        try (TextRecognizer reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)) {
            for (int i = 0; i < Math.min(v.pages(), 8) && out.length() < 30_000; i++) {
                Bitmap b = v.bitmap(i, 1900);
                out.append(Tasks.await(reader.process(InputImage.fromBitmap(b, 0))).getText()).append('\n');
                b.recycle();
            }
        } finally {
            v.close();
        }
        String text = out.length() > 30_000 ? out.substring(0, 30_000) : out.toString();
        vault.write(id + ".t", new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), MAX_DOC);
        return text;
    }

    // --- Empreinte ---

    private interface AfterBio { JSONObject run(Cipher c) throws Exception; }

    private void askBio(int at, int id, Cipher cipher, AfterBio after) {
        main.post(() -> {
            if (bioCancel != null) bioCancel.cancel();
            bioCancel = new CancellationSignal();
            BiometricPrompt.Builder b = new BiometricPrompt.Builder(this)
                    .setTitle(getString(R.string.bio_title))
                    .setNegativeButton(getString(R.string.bio_code), getMainExecutor(),
                            (d, w) -> reply(at, id, no("cancel")));
            if (Build.VERSION.SDK_INT >= 30) {
                b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG);
            }
            b.build().authenticate(new BiometricPrompt.CryptoObject(cipher), bioCancel, getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            work.execute(() -> {
                                JSONObject r;
                                try {
                                    r = after.run(result.getCryptoObject().getCipher());
                                } catch (Exception e) {
                                    r = no("error");
                                }
                                reply(at, id, r);
                            });
                        }

                        @Override
                        public void onAuthenticationError(int code, CharSequence text) {
                            reply(at, id, no("cancel"));
                        }
                    });
        });
    }

    // --- Autres applications ---

    private void launch(int id, int request, Intent i) {
        main.post(() -> {
            waiting = id;
            external = true;
            try {
                startActivityForResult(i, request);
            } catch (RuntimeException e) {
                external = false;
                reply(epoch, id, no("error"));
            }
        });
    }

    private void share(boolean send, JSONObject a) throws Exception {
        String id = a.getString("id");
        String name = a.getString("name");
        String mime = a.getString("mime");
        Uri uri = ShareProvider.offer(this, name, mime, vault.read(id));
        Intent i = send ? new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                : new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).setClipData(ClipData.newRawUri(null, uri));
        main.post(() -> {
            external = true;
            startActivity(Intent.createChooser(i, null));
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        int id = waiting;
        int at = epoch;
        if (result != RESULT_OK || data == null) {
            reply(at, id, no("cancel"));
            return;
        }
        if (request == SCAN) {
            reply(at, id, new JSONObject());
            return;
        }
        if (request == PICK) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
            } else {
                uris.add(data.getData());
            }
            keep(uris);
            reply(at, id, new JSONObject());
            return;
        }
        Uri uri = data.getData();
        String copy = copyId;
        work.execute(() -> {
            JSONObject r;
            try {
                r = ok();
                if (request == RESTORE) {
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        staged = Vault.stage(in, new File(getFilesDir(), "restauration"), device);
                    }
                } else {
                    open();
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        if (request == EXPORT) vault.export(out);
                        else try (Blob.Reader b = vault.read(copy)) { b.copyTo(out); }
                    }
                    if (request == EXPORT) {
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            if (!vault.checkExport(in)) throw new IOException("sauvegarde incomplète");
                        }
                    }
                }
            } catch (Exception e) {
                if (request != RESTORE) {
                    try { // pas de fichier incomplet laissé derrière
                        DocumentsContract.deleteDocument(getContentResolver(), uri);
                    } catch (Exception ignored) {
                        // L'emplacement choisi ne permet pas d'effacer.
                    }
                }
                r = no("error");
            }
            reply(at, id, r);
        });
    }
}
