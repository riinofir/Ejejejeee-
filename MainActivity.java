package com.billing.wifi;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Set;
import java.util.UUID;

/**
 * Cangkang Android untuk Billing WiFi.
 * Memuat index.html dari folder assets dan menyediakan objek "Android" (jembatan JavaScript)
 * yang dipanggil aplikasi: printer Bluetooth, dialog cetak, simpan file, dan warna status bar.
 * Hasil proses asinkron dikirim balik ke halaman lewat window.onNative(id, ok, pesan).
 */
public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + HOST + "/assets/index.html";
    private static final int RC_BT = 11, RC_SAVE = 21, RC_FILE = 31;
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private WebView web;
    private WebView printWeb; // dijaga supaya tidak dibuang sebelum dialog cetak selesai
    private ValueCallback<Uri[]> filePending;
    private String btPendingId;
    private String savePendingId;
    private byte[] savePendingData;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);

        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        WebView.setWebContentsDebuggingEnabled(debuggable);

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // localStorage: tempat data aplikasi
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);                    // abaikan ukuran font sistem agar tata letak tetap

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                openExternal(u); // tautan WhatsApp, telepon, dll. dibuka di aplikasi lain
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (filePending != null) filePending.onReceiveValue(null);
                filePending = cb;
                try {
                    startActivityForResult(p.createIntent(), RC_FILE);
                } catch (Exception e) {
                    filePending = null;
                    return false;
                }
                return true;
            }
        });

        web.addJavascriptInterface(new Bridge(), "Android"); // harus sebelum loadUrl
        web.loadUrl(START_URL);
    }

    // ---------------------------------------------------------------- util

    private void openExternal(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException ignored) {
        }
    }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    private boolean hasBt() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    /** Kirim hasil ke JavaScript: window.onNative(id, ok, pesan). */
    private void cb(final String id, final boolean ok, final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web == null) return;
                web.evaluateJavascript("window.onNative&&window.onNative(" + JSONObject.quote(id) + ","
                        + ok + "," + JSONObject.quote(msg == null ? "" : msg) + ")", null);
            }
        });
    }

    /** Teks nota dijadikan ASCII murni (printer thermal umumnya tidak mengenal huruf beraksen). */
    private static byte[] ascii(String t) {
        String n = Normalizer.normalize(t == null ? "" : t, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            sb.append((c >= 0x20 && c <= 0x7E) || c == '\n' ? c : '?');
        }
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }

    // ---------------------------------------------------------------- jembatan JavaScript

    private class Bridge {

        @JavascriptInterface
        public boolean btOn() {
            try {
                BluetoothAdapter a = adapter();
                return a != null && a.isEnabled();
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean btReady() {
            return hasBt();
        }

        @JavascriptInterface
        public void requestBt(final String id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (hasBt()) {
                        cb(id, true, "ok");
                        return;
                    }
                    btPendingId = id;
                    requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, RC_BT);
                }
            });
        }

        @JavascriptInterface
        public String pairedPrinters() {
            JSONArray arr = new JSONArray();
            try {
                BluetoothAdapter a = adapter();
                if (a != null) {
                    Set<BluetoothDevice> set = a.getBondedDevices();
                    if (set != null) {
                        for (BluetoothDevice d : set) {
                            String n = d.getName();
                            JSONObject o = new JSONObject();
                            o.put("name", n == null || n.isEmpty() ? d.getAddress() : n);
                            o.put("address", d.getAddress());
                            arr.put(o);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            return arr.toString();
        }

        @JavascriptInterface
        public void openBtSettings() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                    } catch (Exception ignored) {
                    }
                }
            });
        }

        @JavascriptInterface
        public void printText(final String id, final String addr, final String text) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    BluetoothSocket sock = null;
                    try {
                        BluetoothAdapter a = adapter();
                        if (a == null || !a.isEnabled()) throw new IllegalStateException("Bluetooth sedang mati");
                        BluetoothDevice d = a.getRemoteDevice(addr);
                        a.cancelDiscovery();
                        try {
                            sock = d.createRfcommSocketToServiceRecord(SPP);
                            sock.connect();
                        } catch (Exception first) {
                            try {
                                if (sock != null) sock.close();
                            } catch (Exception ignored) {
                            }
                            // cadangan untuk printer murah yang tidak mengumumkan layanan SPP
                            sock = (BluetoothSocket) d.getClass()
                                    .getMethod("createRfcommSocket", int.class).invoke(d, 1);
                            sock.connect();
                        }
                        OutputStream o = sock.getOutputStream();
                        byte[] body = ascii(text);
                        byte[] data = new byte[2 + body.length + 4];
                        data[0] = 0x1B;
                        data[1] = 0x40; // ESC @ : reset printer
                        System.arraycopy(body, 0, data, 2, body.length);
                        for (int i = 0; i < 4; i++) data[2 + body.length + i] = 0x0A;
                        for (int i = 0; i < data.length; i += 512) {
                            o.write(data, i, Math.min(512, data.length - i));
                            o.flush();
                            Thread.sleep(20);
                        }
                        Thread.sleep(800); // beri waktu printer menuntaskan buffer sebelum koneksi ditutup
                        cb(id, true, "ok");
                    } catch (SecurityException e) {
                        cb(id, false, "Izin Bluetooth belum diberikan");
                    } catch (Exception e) {
                        String m = e.getMessage();
                        cb(id, false, m == null || m.isEmpty() ? "Gagal terhubung ke printer" : m);
                    } finally {
                        try {
                            if (sock != null) sock.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public void printHtml(final String title, final String html) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        printWeb = new WebView(MainActivity.this);
                        printWeb.setWebViewClient(new WebViewClient() {
                            @Override
                            public void onPageFinished(WebView v, String url) {
                                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                                PrintDocumentAdapter ad = v.createPrintDocumentAdapter(title);
                                PrintAttributes at = new PrintAttributes.Builder()
                                        .setMediaSize(new PrintAttributes.MediaSize("nota58", "Nota 58 mm", 2283, 8000))
                                        .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                                        .build();
                                pm.print(title, ad, at);
                            }
                        });
                        printWeb.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
                    } catch (Exception ignored) {
                    }
                }
            });
        }

        @JavascriptInterface
        public void saveFile(final String id, final String name, final String mime, final String data) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    savePendingId = id;
                    savePendingData = data == null ? new byte[0] : data.getBytes(StandardCharsets.UTF_8);
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType(mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
                    i.putExtra(Intent.EXTRA_TITLE, name);
                    try {
                        startActivityForResult(i, RC_SAVE);
                    } catch (Exception e) {
                        savePendingId = null;
                        savePendingData = null;
                        cb(id, false, "Tidak ada aplikasi penyimpan file");
                    }
                }
            });
        }

        @JavascriptInterface
        public void setStatusColor(final String hex) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        int c = Color.parseColor(hex);
                        getWindow().setStatusBarColor(c);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            View dv = getWindow().getDecorView();
                            int f = dv.getSystemUiVisibility();
                            // latar terang -> ikon status gelap, latar gelap -> ikon terang
                            f = Color.luminance(c) > 0.5f ? (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
                                    : (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
                            dv.setSystemUiVisibility(f);
                        }
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    }

    // ---------------------------------------------------------------- hasil activity & izin

    @Override
    protected void onActivityResult(int req, int res, final Intent data) {
        super.onActivityResult(req, res, data);
        if (req == RC_FILE) {
            if (filePending != null) {
                Uri[] r = res == RESULT_OK ? WebChromeClient.FileChooserParams.parseResult(res, data) : null;
                filePending.onReceiveValue(r);
                filePending = null;
            }
        } else if (req == RC_SAVE) {
            final String id = savePendingId;
            final byte[] bytes = savePendingData;
            savePendingId = null;
            savePendingData = null;
            if (id == null) return;
            if (res != RESULT_OK || data == null || data.getData() == null) {
                cb(id, false, "declined"); // JS menampilkan "Penyimpanan dibatalkan."
                return;
            }
            final Uri uri = data.getData();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try (OutputStream o = getContentResolver().openOutputStream(uri, "wt")) {
                        if (o == null) throw new IllegalStateException("Tidak bisa menulis file");
                        o.write(bytes);
                        o.flush();
                        cb(id, true, "ok");
                    } catch (Exception e) {
                        cb(id, false, "Gagal menyimpan file");
                    }
                }
            }).start();
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == RC_BT && btPendingId != null) {
            String id = btPendingId;
            btPendingId = null;
            boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
            cb(id, ok, ok ? "ok" : "denied");
        }
    }

    // ---------------------------------------------------------------- siklus hidup

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // Tombol kembali menutup tampilan nota lebih dulu; baru keluar dari aplikasi.
        web.evaluateJavascript("(function(){var n=document.getElementById('nota-wrap');"
                + "if(n&&n.classList.contains('show')){n.classList.remove('show');return 1}return 0})()",
                new ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String v) {
                        if (!"1".equals(v)) finish();
                    }
                });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (printWeb != null) {
            printWeb.destroy();
            printWeb = null;
        }
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
