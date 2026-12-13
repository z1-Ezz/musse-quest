package es.z.mussequest;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.net.URI;

/**
 * Musse para Meta Quest 3 (v3.0).
 *
 * Panel cristal minimo de Horizon OS (320x500dp, tema translucido; flota
 * sobre el passthrough del sistema, NO es passthrough inmersivo Spatial
 * SDK ni transparencia garantizada: el compositor puede forzar opaco).
 *  - Hada minimalista (arranque): entidad luminosa, bocadillo efimero.
 *  - «Ei, Musse» (Vosk offline) activa la LLAMADA DE VOZ de la web de
 *    Muse en el WebView (micro abierto = en llamada), NO dicta texto.
 *    Se cuelga con el boton rojo, diciendo «cuelga» (mejor esfuerzo: el
 *    micro lo manda la llamada web) o tocando el ciclo de micro.
 *  - Boton 🎙 verde junto a la hada: dictado de texto aparte, se inserta
 *    en el compositor como un teclado por voz.
 *  - Panel expandido (▦): la web completa.
 *
 * Sin credenciales incrustadas: el login lo hace el usuario en la web.
 */
public class MainActivity extends Activity implements VoiceEngine.Listener {

    private static final String HOME = "https://muse.ai";
    private static final int REQ_FILE = 1001;
    private static final int REQ_AUDIO_WEB = 1002;
    private static final int REQ_AUDIO_VOICE = 1003;
    private static final int REQ_CAMERA = 1004;
    private static final int REQ_PROJECTION = 1005;
    private static final String PERM_HEADSET_CAMERA = "horizonos.permission.HEADSET_CAMERA";

    private static final int BG = Color.TRANSPARENT; // v3.2 transparencia TOTAL: alpha 0, sin velo gris
    private static final int BG_PANEL = Color.argb(238, 0x12, 0x0E, 0x12); // panel legible
    private static final int GREEN = Color.rgb(0x1E, 0xB8, 0x5A); // dictado tipo WhatsApp
    private static final int BAR = Color.rgb(0x1C, 0x18, 0x1C);
    private static final int RED = Color.rgb(0xA5, 0x26, 0x2A);
    private static final int PINK = Color.rgb(0xFF, 0x8C, 0xA8);
    private static final int FG = Color.rgb(0xEE, 0xE6, 0xE2);
    private static final int MUTED = Color.rgb(0xB8, 0xAC, 0xA8);

    private WebView web;
    private ProgressBar progress;
    private LinearLayout errorBox;
    private FrameLayout fairyLayer;
    private LinearLayout panelLayer;
    private Button micCycle;
    private Runnable bubbleHide;
    private Runnable replyPoll;
    private String replyBaseline = "";
    private AvatarView fairy;
    private Button btnHangup, btnMode3d, btnSubs, btnCamera, btnCamSettings, btnProjection;
    private TextView infoCard;
    private boolean projectionMode = false;
    private android.media.projection.MediaProjection mediaProjection;
    private android.hardware.display.VirtualDisplay virtualDisplay;
    private android.media.ImageReader projectionReader;
    private android.os.HandlerThread projectionThread;
    private final java.util.List<byte[]> projectionFrames = new java.util.ArrayList<>();
    private Runnable projectionGrab;
    private boolean pendingCamera = false;
    private int camPermStage = 0; // 0 HEADSET_CAMERA, 1 CAMERA
    private TextView subtitle;
    private int subsMode = 0; // 0 casual (efímero), 1 permanente, 2 apagado
    private TextView micStatus;
    private TextView transcript;
    private Button fairyToggle;
    private Button btnOff, btnWake, btnOpen;
    private Button btnDictate;
    private boolean callActive = false;
    private boolean callStarting = false;
    private boolean dictating = false;
    private Runnable callPoll;
    private Button btnCopy, btnInsert, btnCancelSend;
    private CheckBox autoSendBox;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingAudio;
    private VoiceEngine voice;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String pendingText = "";
    private boolean fairyMode = true; // true = hada minimalista (arranque)
    // Modo cámara v3.2: retícula + clip, sin avatar, permanece tras responder
    private boolean cameraMode = false;
    private boolean clipRecording = false;
    private boolean clipSending = false;
    private CameraClipRecorder clipRecorder;
    private ReticleView reticle;
    private TextView recLabel, camStatus, camHint;
    private Button btnCamClose, btnCamSend;
    private LinearLayout topLeftBox, bottomBox;
    private long clipStartMs = 0;
    private Runnable recTimer;
    private java.io.File questionWav;
    private static final long CLIP_MAX_MS = 60000;
    private Runnable sendCountdown;

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // Cristal: ventana translucida, sin dim, alpha casi total (la hada
        // no debe lavarse); el alpha bajo va en los fondos de las vistas.
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        getWindow().setDimAmount(0f);
        WindowManager.LayoutParams wlp = getWindow().getAttributes();
        wlp.alpha = 1.0f; // sin atenuar avatar/botones; la transparencia va en los fondos (alpha 0)
        getWindow().setAttributes(wlp);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        prefs = getSharedPreferences("musse", MODE_PRIVATE);
        fairyMode = true; // arranque siempre en hada minimalista, sin ventana de chat
        voice = new VoiceEngine(this, this);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(glassBg());
        panelLayer = new LinearLayout(this);
        panelLayer.setOrientation(LinearLayout.VERTICAL);
        panelLayer.setBackgroundColor(BG_PANEL);

        // --- Barra nativa mínima ---
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(BAR);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(4), dp(8), dp(4));
        bar.addView(barButton("←", "Atrás", v -> {
            if (web.canGoBack()) web.goBack();
        }));
        bar.addView(barButton("↻", "Recargar", v -> {
            hideError();
            if (web.getUrl() == null) web.loadUrl(HOME); else web.reload();
        }));
        bar.addView(barButton("⌂", "Inicio: muse.ai", v -> {
            hideError();
            web.loadUrl(HOME);
        }));

        TextView title = new TextView(this);
        title.setText("Musse");
        title.setTextColor(FG);
        title.setTextSize(20);
        title.setGravity(Gravity.CENTER);
        bar.addView(title, new LinearLayout.LayoutParams(0, dp(56), 1f));

        fairyToggle = barButton("✦", "Volver a Musse", v -> setFairyMode(true));
        fairyToggle.setLayoutParams(new LinearLayout.LayoutParams(dp(88), dp(56)));
        bar.addView(fairyToggle);
        bar.addView(barButton("↗", "Abrir en el navegador de Quest", v -> openInBrowser()));
        panelLayer.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.getProgressDrawable().setTint(RED);
        panelLayer.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4)));

        // Controles completos de micro: solo en el panel expandido
        panelLayer.addView(buildMicControls(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // --- Ventana de conversación (web) + error ---
        FrameLayout frame = new FrameLayout(this);
        web = new WebView(this);
        web.setBackgroundColor(Color.TRANSPARENT);
        frame.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        errorBox = buildErrorBox();
        errorBox.setVisibility(View.GONE);
        frame.addView(errorBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        panelLayer.addView(frame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(panelLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fairyLayer = buildFairyLayer();
        root.addView(fairyLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        setupWebView();
        applyFairyMode();

        boolean restored = saved != null && web.restoreState(saved) != null;
        if (!restored) web.loadUrl(HOME);

        // Restaura el modo de micro elegido (si hay permiso; si no, silencio)
        int savedVoice = prefs.getInt("voiceMode", VoiceEngine.MODE_OFF);
        if (savedVoice == VoiceEngine.MODE_WAKE
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
            voice.setMode(savedVoice);
        }
        refreshVoiceButtons();
        updateMicStatus();
        subsMode = prefs.getInt("subsMode", 1); // v3.5 permanente por defecto
        fairy.setMode3d(true); // v3.5: permanentemente 3D, sin toggle
        refreshHorizonButtons();
        if (subsMode == 1) showSubtitle("Subtítulos activados \u2713\nMusse está hablando\u2026");
        else showBubble("✦ Estoy aquí. Di «Ei, Musse» y te llamo; 🎙 dictar; 📷 ¿qué estoy viendo?", 8000);
        startCaptionPoll();
    }

    // ------------------------------------------------------------ zona hada

    /** Controles completos de micro (solo visibles en panel expandido). */
    private LinearLayout buildMicControls() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Color.argb(220, 0x16, 0x0E, 0x14));
        LinearLayout modes = new LinearLayout(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        modes.setGravity(Gravity.CENTER);
        modes.setPadding(dp(4), dp(4), dp(4), dp(2));
        btnOff = modeButton("🔇", v -> chooseVoiceMode(VoiceEngine.MODE_OFF));
        btnOff.setContentDescription("Silencio: sin escucha");
        btnWake = modeButton("✦ Ei, Musse", v -> chooseVoiceMode(VoiceEngine.MODE_WAKE));
        btnWake.setContentDescription("Escuchar Ei Musse para activar la llamada de voz");
        btnOpen = modeButton("📞 Llamar", v -> toggleCall());
        btnOpen.setContentDescription("Llamar o colgar la llamada de voz con Musse");
        modes.addView(btnOff);
        modes.addView(btnWake);
        modes.addView(btnOpen);
        wrap.addView(modes);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER);
        autoSendBox = new CheckBox(this);
        autoSendBox.setText("Dictado 🎙: enviar solo (2 s)");
        autoSendBox.setTextColor(FG);
        autoSendBox.setTextSize(14);
        autoSendBox.setChecked(prefs.getBoolean("autoSend", true));
        autoSendBox.setOnCheckedChangeListener((b, checked) ->
                prefs.edit().putBoolean("autoSend", checked).apply());
        row2.addView(autoSendBox);
        wrap.addView(row2);
        return wrap;
    }

    /**
     * Fondo cristal sin marco (v2.3): solo el alpha muy bajo de la v2.2,
     * sin borde ni esquinas redondeadas que delimiten el rectángulo.
     * Si Horizon OS dibuja su propio marco de sistema alrededor del
     * panel, ese no se puede quitar desde la app.
     */
    /** v3.2: transparencia total, alpha 0, sin tinte ni velo gris.
     *  Solo se ven el avatar vivo y los botones. Si Horizon OS fuerza
     *  superficie opaca en el panel, ese límite es del sistema. */
    private GradientDrawable glassBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.TRANSPARENT);
        return g;
    }

    /**
     * Modo hada minimalista: la hada ocupa todo el panel pequeno sobre
     * fondo casi negro, un bocadillo efimero junto a ella y dos botones
     * discretos abajo (micro y expandir panel). Sin ventana de chat.
     */
    private FrameLayout buildFairyLayer() {
        FrameLayout layer = new FrameLayout(this);
        layer.setBackground(glassBg());

        fairy = new AvatarView(this);
        layer.addView(fairy, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Bocadillo pequeno, pegado a la hada (centro, algo por encima)
        transcript = new TextView(this);
        transcript.setTextColor(Color.rgb(0x2A, 0x12, 0x18));
        transcript.setTextSize(16);
        transcript.setGravity(Gravity.CENTER);
        transcript.setPadding(dp(16), dp(10), dp(16), dp(10));
        transcript.setMaxLines(4);
        GradientDrawable bubbleBg = new GradientDrawable();
        bubbleBg.setColor(Color.argb(235, 255, 238, 242));
        bubbleBg.setCornerRadius(dp(20));
        bubbleBg.setStroke(dp(2), Color.rgb(0xA5, 0x26, 0x2A));
        transcript.setBackground(bubbleBg);
        transcript.setElevation(dp(24));
        transcript.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(272),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        blp.topMargin = dp(56);
        layer.addView(transcript, blp);

        // Subtítulos permanentes: globito debajo, ella se desplaza arriba
        subtitle = new TextView(this);
        subtitle.setTextColor(Color.rgb(0x2A,0x12,0x18));
        subtitle.setTextSize(17);
        subtitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        subtitle.setElevation(dp(24));
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(dp(16), dp(10), dp(16), dp(10));
        subtitle.setMaxLines(5);
        GradientDrawable subBg = new GradientDrawable();
        subBg.setColor(Color.argb(240, 255, 244, 248));
        subBg.setStroke(dp(2), Color.rgb(0xE8, 0x7A, 0x90));
        subBg.setCornerRadius(dp(22));
        subtitle.setBackground(subBg);
        subtitle.setVisibility(View.GONE);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(288),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        slp.bottomMargin = dp(78);
        layer.addView(subtitle, slp);


        // v3.3: única tarjeta pequeña a la izquierda (frase/subtítulos/respuesta)
        infoCard = new TextView(this);
        infoCard.setText("Musse\nTe estoy viendo. Pregúntame.  ›");
        infoCard.setTextColor(Color.WHITE); infoCard.setTextSize(15);
        infoCard.setPadding(dp(14), dp(10), dp(14), dp(10)); infoCard.setMaxLines(6);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.argb(225, 10, 14, 16)); cardBg.setCornerRadius(dp(16));
        infoCard.setBackground(cardBg); infoCard.setElevation(dp(20));
        FrameLayout.LayoutParams iclp = new FrameLayout.LayoutParams(dp(150),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL);
        iclp.leftMargin = dp(8); iclp.topMargin = dp(70);
        infoCard.setVisibility(View.GONE); layer.addView(infoCard, iclp);

        // Cámara: esquina superior derecha, píldora Horizon
        btnCamera = horizonButton("📷", v -> captureAndAsk());
        btnCamera.setContentDescription("Ver a través de las cámaras de Quest: qué estoy viendo");
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(56), dp(56),
                Gravity.TOP | Gravity.END);
        clp.topMargin = dp(10); clp.rightMargin = dp(10);
        layer.addView(btnCamera, clp);
        // Si el permiso se deniega: botón directo a ajustes de la app
        btnCamSettings = horizonButton("⚙ Abrir ajustes", v -> openAppSettings());
        btnCamSettings.setContentDescription("Abrir ajustes de Musse para conceder el permiso de cámara");
        btnCamSettings.setVisibility(View.GONE);
        btnCamSettings.setElevation(dp(24));
        FrameLayout.LayoutParams splp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(52),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        splp.topMargin = dp(76);
        layer.addView(btnCamSettings, splp);

        btnProjection = horizonButton("🖥 Compartir pantalla (plan B)", v -> requestProjection());
        btnProjection.setContentDescription("Fallback MediaProjection del post: compartir pantalla MR");
        btnProjection.setVisibility(View.GONE); btnProjection.setElevation(dp(25));
        FrameLayout.LayoutParams pblp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(52), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        pblp.topMargin = dp(134); layer.addView(btnProjection, pblp);
        // CC esquina superior izquierda; 2D/3D baja a periferia inferior
        LinearLayout topLeft = new LinearLayout(this);
        topLeftBox = topLeft;
        topLeft.setOrientation(LinearLayout.HORIZONTAL);
        btnSubs = horizonButton("CC", v -> cycleSubs());
        btnSubs.setContentDescription("Subtítulos: casual, permanente o apagado");
        topLeft.addView(btnSubs);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        tlp.topMargin = dp(10); tlp.leftMargin = dp(10);
        layer.addView(topLeft, tlp);
        // Colgar pequeñito debajo de Musse, solo en llamada
        btnHangup = horizonButton("✕", v -> hangupCall());
        btnHangup.setContentDescription("Colgar la llamada");
        btnHangup.setVisibility(View.GONE);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                dp(56), dp(56), Gravity.BOTTOM | Gravity.END);
        hlp.bottomMargin = dp(10); hlp.rightMargin = dp(10);
        layer.addView(btnHangup, hlp);

        // Acciones del dictado: solo cuando hacen falta, sobre los botones
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        btnInsert = modeButton("Insertar", v -> insertPending(false));
        btnCopy = modeButton("Copiar", v -> copyPending());
        btnCancelSend = modeButton("Cancelar envío", v -> cancelCountdown());
        btnInsert.setVisibility(View.GONE);
        btnCopy.setVisibility(View.GONE);
        btnCancelSend.setVisibility(View.GONE);
        actions.addView(btnInsert);
        actions.addView(btnCopy);
        actions.addView(btnCancelSend);
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        alp.bottomMargin = dp(76);
        layer.addView(actions, alp);

        // Estado del micro, discreto, abajo a la izquierda
        micStatus = new TextView(this);
        micStatus.setTextColor(PINK);
        micStatus.setTextSize(13);
        micStatus.setPadding(dp(12), dp(4), dp(12), dp(4));
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        mlp.bottomMargin = dp(64);
        layer.addView(micStatus, mlp);

        // Botones discretos: dictado 🎙 verde (texto), llamada/ciclo y panel
        LinearLayout bottom = new LinearLayout(this);
        bottomBox = bottom;
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER); bottom.setPadding(dp(10),0,dp(70),0);
        btnDictate = modeButton("🎙", v -> toggleDictation());
        btnDictate.setContentDescription("Dictar texto al chat, como el micro de WhatsApp");
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(GREEN);
        btnDictate.setBackground(dg);
        btnDictate.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
        micCycle = horizonButton("🔇", v -> cycleVoiceMode());
        micCycle.setContentDescription("Silencio, Ei Musse para llamar, o colgar si hay llamada");
        Button expand = horizonButton("▦", v -> setFairyMode(false));
        expand.setContentDescription("Abrir el panel completo de chat");
        bottom.addView(btnDictate);
        bottom.addView(micCycle);
        bottom.addView(expand);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dlp.bottomMargin = dp(10);
        layer.addView(bottom, dlp);

        // --- Modo cámara: retícula a pantalla completa del panel ---
        reticle = new ReticleView(this);
        reticle.setVisibility(View.GONE);
        layer.addView(reticle, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        recLabel = new TextView(this);
        recLabel.setTextColor(Color.rgb(0xFF, 0x5C, 0x6E));
        recLabel.setTextSize(16);
        recLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        recLabel.setVisibility(View.GONE);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        rlp.topMargin = dp(12); rlp.leftMargin = dp(14);
        layer.addView(recLabel, rlp);
        btnCamClose = horizonButton("✕ Salir", v -> exitCameraMode());
        btnCamClose.setContentDescription("Salir del modo cámara y volver a Musse");
        btnCamClose.setVisibility(View.GONE);
        FrameLayout.LayoutParams xlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(52), Gravity.TOP | Gravity.END);
        xlp.topMargin = dp(8); xlp.rightMargin = dp(10);
        layer.addView(btnCamClose, xlp);
        camStatus = new TextView(this);
        camStatus.setTextColor(Color.WHITE);
        camStatus.setTextSize(15);
        camStatus.setGravity(Gravity.CENTER);
        camStatus.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable csBg = new GradientDrawable();
        csBg.setColor(Color.argb(200, 10, 10, 14));
        csBg.setCornerRadius(dp(18));
        camStatus.setBackground(csBg);
        camStatus.setVisibility(View.GONE);
        FrameLayout.LayoutParams cslp = new FrameLayout.LayoutParams(dp(296),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        cslp.bottomMargin = dp(128);
        layer.addView(camStatus, cslp);
        camHint = new TextView(this);
        camHint.setTextColor(Color.rgb(0xFF, 0xD9, 0xE2));
        camHint.setTextSize(16);
        camHint.setGravity(Gravity.CENTER);
        camHint.setMaxLines(3);
        camHint.setPadding(dp(14), dp(6), dp(14), dp(6));
        camHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams chlp = new FrameLayout.LayoutParams(dp(300),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        chlp.bottomMargin = dp(76);
        layer.addView(camHint, chlp);
        btnCamSend = horizonButton("⏹ Enviar ya", v -> {
            if (!clipRecording) return;
            if (callActive || callStarting) finishClip("");
            else voice.finishDictation(); // entrega la pregunta y para el clip
        });
        btnCamSend.setContentDescription("Terminar el clip y enviarlo a Musse ya");
        btnCamSend.setVisibility(View.GONE);
        FrameLayout.LayoutParams bslp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(52),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bslp.bottomMargin = dp(12);
        layer.addView(btnCamSend, bslp);
        return layer;
    }

    private void toggleMode3d() {
        boolean on = !fairy.isMode3d();
        fairy.setMode3d(on);
        prefs.edit().putBoolean("mode3d", on).apply();
        refreshHorizonButtons();
        showBubble(on ? "Avatar 3D provisional ✦" : "Avatar 2D", 3500);
    }

    private void cycleSubs() {
        subsMode = (subsMode + 1) % 3;
        prefs.edit().putInt("subsMode", subsMode).apply();
        refreshHorizonButtons();
        if (subsMode == 1) {
            // Permanente: globito visible YA, Musse sube, nunca invisible
            fairy.setShiftUp(true);
            showSubtitle("Subtítulos activados \u2713\nMusse está hablando\u2026");
            startCaptionPoll();
        } else if (subsMode == 0) {
            if (subtitle != null) subtitle.setVisibility(View.GONE);
            fairy.setShiftUp(false);
            showBubble("Subtítulos activados \u2713 (casual: globito con cada frase)", 6000);
            startCaptionPoll();
        } else {
            if (subtitle != null) subtitle.setVisibility(View.GONE);
            fairy.setShiftUp(false);
            showTranscriptDirect("Subtítulos apagados", 3000);
        }
    }

    /** Globito permanente: alto contraste, encima de todo, sin auto-ocultar. */
    private void showSubtitle(String text) {
        if (subtitle == null || text == null || text.isEmpty()) return;
        subtitle.setText(text);
        if (infoCard != null) infoCard.setText("Musse\n" + text + "  ›");
        subtitle.setAlpha(1f);
        subtitle.setVisibility(View.VISIBLE);
        subtitle.bringToFront();
        fairy.setShiftUp(true);
    }

    private void showTranscriptDirect(String text, long millis) {
        if (transcript == null) return;
        transcript.setText(text);
        transcript.setAlpha(1f);
        transcript.setVisibility(View.VISIBLE);
        transcript.bringToFront();
        if (bubbleHide != null) ui.removeCallbacks(bubbleHide);
        bubbleHide = () -> transcript.animate().alpha(0f).setDuration(600)
                .withEndAction(() -> transcript.setVisibility(View.GONE)).start();
        if (millis > 0) ui.postDelayed(bubbleHide, millis);
    }

    /**
     * En llamada, sondea la web en busca del texto de lo que Musse dice
     * y lo vuelca al globito CC. Si la web no expone el texto, el globito
     * permanente queda con «Musse está hablando\u2026»: nunca invisible.
     */
    private Runnable captionPoll;
    private String captionBaseline = "";
    // v3.4 diagnóstico: el sondeo v3.1-v3.3 solo buscaba selectores de
    // chat ([data-message-author-role=assistant]...) que en llamada de
    // voz no existen en el DOM, y volcaba a bocadillo casual, nunca al
    // permanente: por eso solo se veía «Subtítulos activados / Musse
    // está hablando…». Ahora: MutationObserver + escaneo amplio
    // (aria-live, caption/transcript/subtitle, bloques de texto) y
    // volcado al bocadillo permanente si CC permanente.
    private static final String CAPTION_JS =
        "(function(){try{"
        +"if(!window.__mqObs){window.__mqCap='';"
        +"var bad=/^(enviar|send|llamar|call|colgar|hang|mute|silenciar|activar|desactivar|subt[ií]tulos|captions?|settings|ajustes|nuevo chat|new chat)$/i;"
        +"var pick=function(){var cands=[];"
        +"var sels=['[aria-live]','[class*=caption i]','[class*=transcript i]','[class*=subtitle i]',"
        +"'[data-message-author-role=\"assistant\"]','[data-testid*=assistant i]','main p','main div'];"
        +"for(var k=0;k<sels.length;k++){var els=document.querySelectorAll(sels[k]);"
        +"for(var i=0;i<els.length;i++){var e=els[i];if(e.children.length>3)continue;"
        +"var t=(e.innerText||'').trim().replace(/\\s+/g,' ');"
        +"if(t.length>8&&t.length<600&&!bad.test(t))cands.push(t);}}"
        +"if(cands.length)window.__mqCap=cands[cands.length-1];};"
        +"window.__mqObs=new MutationObserver(function(){pick();});"
        +"window.__mqObs.observe(document.body,{childList:true,subtree:true,characterData:true});pick();}"
        +"return window.__mqCap||'';}catch(e){return '';}})()";
    private void startCaptionPoll() {
        if (captionPoll != null) ui.removeCallbacks(captionPoll);
        captionPoll = new Runnable() {
            @Override public void run() {
                if (subsMode == 2) return;
                if (true) { // v3.5 sondeo siempre: llamada y chat
                    web.evaluateJavascript(CAPTION_JS, value -> {
                        String t = "";
                        try {
                            if (value != null && !"null".equals(value))
                                t = new JSONObject("{\"v\":" + value + "}").getString("v").trim();
                        } catch (Exception ignored) {}
                        if (!t.isEmpty() && !t.equals(captionBaseline)) {
                            captionBaseline = t;
                            String shown = t.length() > 220 ? "\u2026" + t.substring(t.length() - 220) : t;
                            if (subsMode == 1) showSubtitle(shown);
                            else showBubble(shown, 9000);
                        }
                    });
                }
                ui.postDelayed(this, 700);
            }
        };
        ui.postDelayed(captionPoll, 500);
    }

    /** v3.4 intento de aislar el avatar animado real de la llamada web:
     *  busca video/canvas grande en el DOM; si aparece, lo escala a
     *  pantalla y oculta el resto de la interfaz web (la capa nativa
     *  transparente queda encima con bocadillo/botones). Si la web no
     *  lo expone, devuelve 'none' y se usa el asset de frames vivo. */
    private void tryIsolateWebAvatar() {
        String js = "(function(){try{var best=null,area=0;"
            +"document.querySelectorAll('video,canvas').forEach(function(e){"
            +"var r=e.getBoundingClientRect(),a=r.width*r.height;"
            +"if(a>area&&r.width>80){area=a;best=e;}});"
            +"if(!best)return 'none';"
            +"best.style.cssText+=';position:fixed;inset:0;width:100vw;height:100vh;"
            +"object-fit:contain;z-index:2147483646;background:transparent;';"
            +"document.body.style.background='transparent';"
            +"return best.tagName+':'+Math.round(area);}catch(e){return 'err';}})()";
        web.evaluateJavascript(js, v -> {
            if (v != null && v.contains("VIDEO") || v != null && v.contains("CANVAS"))
                showBubble("✦ Avatar web aislado en pantalla.", 5000);
        });
    }

    private void refreshHorizonButtons() {
        if (btnMode3d != null) btnMode3d.setText(fairy != null && fairy.isMode3d() ? "3D" : "2D");
        if (btnSubs != null) btnSubs.setText(subsMode == 0 ? "CC·" : subsMode == 1 ? "CC●" : "CC✕");
    }

    /** 📷 Modo cámara v3.2 (retícula + clip, como gafas inteligentes):
     *  al pulsar, el avatar desaparece, aparece la retícula 4:3 que
     *  delimita qué entra en cuadro y empieza a grabar un clip del
     *  passthrough mientras Z pregunta; al callarse (~2,8 s de
     *  silencio) para, envía el clip al chat con su pregunta transcrita
     *  y SIGUE en modo cámara viendo a través para seguir preguntando.
     *  Salida solo manual (✕ Salir). Máx. 60 s por clip.
     *  Permisos de uno en uno (v3.1): HEADSET_CAMERA, luego CAMERA,
     *  y si ambos se deniegan botón directo a ajustes. */
    private void captureAndAsk() {
        if (cameraMode) { exitCameraMode(); return; }
        boolean granted = checkSelfPermission(PERM_HEADSET_CAMERA) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            pendingCamera = true;
            camPermStage = 0;
            showBubble("📷 Te pido el permiso de cámara del visor: acepta el diálogo del sistema.", 8000);
            requestPermissions(new String[]{PERM_HEADSET_CAMERA}, REQ_CAMERA);
            return;
        }
        pendingCamera = false;
        if (btnCamSettings != null) btnCamSettings.setVisibility(View.GONE);
        enterCameraMode();
    }

    private void resizePanel(int wDp, int hDp) {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.width = dp(wDp); lp.height = dp(hDp);
            getWindow().setAttributes(lp);
        } catch (Exception ignored) {}
    }
    private void enterCameraMode() {
        cameraMode = true;
        // v3.5 correccion Z: SIN redimensionar; reticula al tamano actual
        setFairyMode(true);
        // Fuera avatar e interfaz: solo retícula + REC + lo mínimo
        fairy.setVisibility(View.GONE);
        btnCamera.setVisibility(View.GONE);
        if (topLeftBox != null) topLeftBox.setVisibility(View.GONE);
        if (bottomBox != null) bottomBox.setVisibility(View.GONE);
        micStatus.setVisibility(View.GONE);
        btnHangup.setVisibility(View.GONE);
        if (transcript != null) transcript.setVisibility(View.GONE);
        if (subtitle != null) subtitle.setVisibility(View.GONE);
        if (infoCard != null) infoCard.setVisibility(View.GONE);
        if (btnProjection != null) btnProjection.setVisibility(View.GONE);
        if (btnCamSettings != null) btnCamSettings.setVisibility(View.GONE);
        reticle.setVisibility(View.VISIBLE);
        recLabel.setVisibility(View.VISIBLE);
        btnCamClose.setVisibility(View.VISIBLE);
        btnCamSend.setVisibility(View.VISIBLE);
        camStatus.setVisibility(View.VISIBLE);
        camHint.setVisibility(View.VISIBLE);
        reticle.bringToFront();
        recLabel.bringToFront();
        btnCamClose.bringToFront();
        camStatus.bringToFront();
        camHint.bringToFront();
        btnCamSend.bringToFront();
        setCamStatus("👁 Viendo a través. Lo que entra en la retícula es lo que veo. "
                + "Pregúntame: «¿qué estás viendo?», «¿qué te parece esto?»…");
        camHint.setText("🎙 Te escucho…");
        startClip();
    }

    private void exitCameraMode() {
        if (!cameraMode) return;
        cameraMode = false;
        // v3.5: sin resize al salir tampoco
        clipRecording = false;
        clipSending = false;
        if (recTimer != null) ui.removeCallbacks(recTimer);
        if (clipRecorder != null) { clipRecorder.discard(); clipRecorder = null; }
        stopProjectionCapture();
        voice.setMode(VoiceEngine.MODE_OFF);
        reticle.setVisibility(View.GONE);
        recLabel.setVisibility(View.GONE);
        btnCamClose.setVisibility(View.GONE);
        btnCamSend.setVisibility(View.GONE);
        camStatus.setVisibility(View.GONE);
        camHint.setVisibility(View.GONE);
        fairy.setVisibility(View.VISIBLE);
        btnCamera.setVisibility(View.VISIBLE);
        if (topLeftBox != null) topLeftBox.setVisibility(View.VISIBLE);
        if (bottomBox != null) bottomBox.setVisibility(View.VISIBLE);
        micStatus.setVisibility(View.VISIBLE);
        restoreWake();
        updateMicStatus();
        showBubble("✦ Aquí estoy otra vez.", 4000);
    }

    private void setCamStatus(String text) {
        if (camStatus != null) {
            camStatus.setText(text);
            camStatus.setVisibility(View.VISIBLE);
            camStatus.bringToFront();
        }
    }

    /** Empieza un clip nuevo (al entrar y tras cada respuesta, sin salir). */
    private void startClip() {
        if (!cameraMode || clipRecording) return;
        if (projectionMode) { startProjectionClip(); return; }
        clipSending = false;
        questionWav = new java.io.File(getCacheDir(),
                "quest-pregunta-" + System.currentTimeMillis() + ".wav");
        clipRecorder = new CameraClipRecorder(this);
        clipRecorder.start(new CameraClipRecorder.Callback() {
            @Override public void onStarted() {
                ui.post(() -> {
                    if (!cameraMode) return;
                    clipRecording = true;
                    clipStartMs = System.currentTimeMillis();
                    startRecTimer();
                    // Escucha la pregunta y detecta el silencio final.
                    // En llamada web el micro lo manda la llamada: clip sin
                    // transcripción y parada manual/máximo (documentado).
                    if (!callActive && !callStarting
                            && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                                    == PackageManager.PERMISSION_GRANTED) {
                        voice.setQuestionWav(questionWav);
                        voice.setPaused(false);
                        voice.setMode(VoiceEngine.MODE_QUESTION);
                    } else {
                        camHint.setText("🎙 En llamada: pregunta en voz alta y toca ⏹ Enviar ya.");
                    }
                });
            }
            @Override public void onStopped(java.io.File mp4,
                    java.util.List<byte[]> keyframes, long durationMs) {
                ui.post(() -> sendClipToChat(mp4, keyframes, durationMs));
            }
            @Override public void onError(String msg) {
                ui.post(() -> {
                    clipRecording = false;
                    if (recTimer != null) ui.removeCallbacks(recTimer);
                    recLabel.setText("● REC —");
                    setCamStatus("📷 " + msg + " Plan B del post: toca Compartir pantalla."); if (btnProjection != null) { btnProjection.setVisibility(View.VISIBLE); btnProjection.bringToFront(); }
                });
            }
        });
    }

    private void startRecTimer() {
        if (recTimer != null) ui.removeCallbacks(recTimer);
        recTimer = new Runnable() {
            @Override public void run() {
                if (!cameraMode || !clipRecording) return;
                long elapsed = System.currentTimeMillis() - clipStartMs;
                long sec = elapsed / 1000;
                recLabel.setText(String.format("● REC %d:%02d / 1:00", sec / 60, sec % 60));
                if (elapsed >= CLIP_MAX_MS) {
                    setCamStatus("⏱ Clip de 60 s completo: lo envío y sigo viendo a través.");
                    finishClip("");
                    return;
                }
                if (elapsed >= CLIP_MAX_MS - 5000)
                    camHint.setText("⏱ Quedan " + (60 - sec) + " s de clip…");
                ui.postDelayed(this, 500);
            }
        };
        ui.post(recTimer);
    }

    private String pendingQuestion = "";

    /** Para el clip (silencio, ⏹ o máximo) y lo envía; el modo sigue. */
    private void finishClip(String question) {
        if (!clipRecording || clipSending) return;
        clipSending = true;
        clipRecording = false;
        pendingQuestion = question == null ? "" : question.trim();
        if (recTimer != null) ui.removeCallbacks(recTimer);
        recLabel.setText("● Enviando…");
        setCamStatus("📤 Enviando el clip a Musse… Sigo viendo a través, no salgo del modo.");
        voice.setMode(VoiceEngine.MODE_OFF);
        if (projectionMode) {
            stopProjectionGrab();
            java.util.List<byte[]> frames = new java.util.ArrayList<>(projectionFrames);
            String q = pendingQuestion.isEmpty() ? "¿Qué estás viendo? Descríbelo y guárdalo en contexto." : pendingQuestion;
            attachKeyframes(frames, "Esto es mi pantalla MR capturada con MediaProjection (passthrough + elementos virtuales, recorte del centro limpio). Mi pregunta: «" + q + "». Analiza lo real y lo virtual juntos, respóndeme en contexto y guárdalo. Sigo viendo a través.", "🖥 Fotogramas de pantalla MR enviados (plan B MediaProjection).");
            return;
        }
        if (clipRecorder != null) clipRecorder.stop();
    }

    private void sendClipToChat(java.io.File mp4, java.util.List<byte[]> keyframes,
                                long durationMs) {
        // Mezcla la pregunta (WAV) dentro del MP4 como AAC si se puede
        new Thread(() -> {
            java.io.File finalMp4 = mp4;
            boolean audioInside = false;
            if (questionWav != null && questionWav.exists() && questionWav.length() > 4000) {
                java.io.File mixed = AudioMuxer.mux(mp4, questionWav, getCacheDir());
                if (mixed != null) { finalMp4 = mixed; audioInside = true; }
            }
            final java.io.File toSend = finalMp4;
            final boolean inside = audioInside;
            ui.post(() -> attachClip(toSend, keyframes, inside));
        }, "musse-mux").start();
    }

    private void attachClip(java.io.File mp4, java.util.List<byte[]> keyframes,
                            boolean audioInside) {
        String question = pendingQuestion.isEmpty()
                ? "¿Qué estás viendo? Descríbelo, dame tu opinión o una indicación, "
                  + "y guárdalo en contexto."
                : pendingQuestion;
        String prompt = "Esto es un clip de lo que estoy viendo a través de las cámaras "
                + "de mis Meta Quest 3 (lo que entraba en la retícula). Mi pregunta: «"
                + question + "». Respóndeme y guárdalo en contexto. Sigo en modo cámara "
                + "viendo a través por si te pregunto más cosas.";
        byte[] bytes = null;
        try {
            if (mp4 != null && mp4.exists() && mp4.length() < 12_000_000) {
                bytes = java.nio.file.Files.readAllBytes(mp4.toPath());
            }
        } catch (Exception ignored) {}
        if (bytes == null) {
            attachKeyframes(keyframes, prompt,
                    "📷 El clip era demasiado grande para adjuntarlo: envío fotogramas clave.");
            return;
        }
        String b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
        String js = attachFilesJs(new String[][]{
                {b64, "quest-clip.mp4", "video/mp4"}});
        web.evaluateJavascript(js, value -> {
            String v = value == null ? "" : value;
            if (v.contains("ok")) {
                pendingText = prompt;
                ui.postDelayed(() -> { insertPending(false); forceSendSoon(); }, 1200);
                setCamStatus("✅ Clip enviado" + (audioInside ? " con tu pregunta dentro" : "")
                        + ". Musse responde en el chat; sigo viendo a través: "
                        + "pregunta otra cosa o toca ✕ Salir.");
                restartClipSoon();
            } else {
                attachKeyframes(keyframes, prompt,
                        "📷 La web no acepta vídeo aquí (" + v
                        + "): envío fotogramas clave + tu pregunta transcrita.");
            }
        });
    }

    /** Fallback: fotogramas clave JPEG + transcripción, avisando en pantalla. */
    private void attachKeyframes(java.util.List<byte[]> keyframes, String prompt, String notice) {
        setCamStatus(notice);
        if (keyframes == null || keyframes.isEmpty()) {
            pendingText = prompt;
            ui.postDelayed(() -> { insertPending(false); forceSendSoon(); }, 600);
            restartClipSoon();
            return;
        }
        String[][] files = new String[keyframes.size()][3];
        for (int i = 0; i < keyframes.size(); i++) {
            files[i][0] = android.util.Base64.encodeToString(
                    keyframes.get(i), android.util.Base64.NO_WRAP);
            files[i][1] = "quest-vista-" + (i + 1) + ".jpg";
            files[i][2] = "image/jpeg";
        }
        web.evaluateJavascript(attachFilesJs(files), value -> {
            pendingText = prompt;
            ui.postDelayed(() -> { insertPending(false); forceSendSoon(); }, 1200);
            setCamStatus(notice + " Sigo viendo a través: pregunta otra cosa o ✕ Salir.");
            restartClipSoon();
        });
    }

    /** Tras enviar, graba el siguiente clip sin salir del modo cámara. */
    private void restartClipSoon() {
        clipSending = false;
        clipRecording = false;
        pendingQuestion = "";
        camHint.setText("🎙 Te escucho…");
        ui.postDelayed(this::startClip, 1500);
    }

    private void forceSendSoon() {
        // En modo cámara el envío no depende del checkbox de dictado
        ui.postDelayed(() -> {
            if (!autoSendBox.isChecked()) sendInWeb();
        }, 2600);
    }

    /** JS: adjunta archivos al input de la web si su accept lo permite. */
    private String attachFilesJs(String[][] files) {
        StringBuilder arr = new StringBuilder("[");
        for (int i = 0; i < files.length; i++) {
            if (i > 0) arr.append(",");
            arr.append("{b:").append(org.json.JSONObject.quote(files[i][0]))
               .append(",n:").append(org.json.JSONObject.quote(files[i][1]))
               .append(",t:").append(org.json.JSONObject.quote(files[i][2])).append("}");
        }
        arr.append("]");
        return "(function(){try{"
            + "var files=" + arr + ";"
            + "var inputs=document.querySelectorAll('input[type=file]');"
            + "var inp=null;"
            + "for(var j=0;j<inputs.length;j++){var ac=(inputs[j].accept||'').toLowerCase();"
            + "var ok=true;"
            + "for(var k=0;k<files.length;k++){var fam=files[k].t.split('/')[0];"
            + "if(ac&&ac.indexOf(fam)<0&&ac.indexOf('*/*')<0)ok=false;}"
            + "if(ok){inp=inputs[j];break;}}"
            + "if(!inp)return 'noinput-accept';"
            + "var dt=new DataTransfer();"
            + "for(var i=0;i<files.length;i++){var bin=atob(files[i].b);"
            + "var a=new Uint8Array(bin.length);"
            + "for(var m=0;m<bin.length;m++)a[m]=bin.charCodeAt(m);"
            + "dt.items.add(new File([a],files[i].n,{type:files[i].t}));}"
            + "inp.files=dt.files;"
            + "inp.dispatchEvent(new Event('change',{bubbles:true}));"
            + "inp.dispatchEvent(new Event('input',{bubbles:true}));"
            + "return 'ok';}catch(e){return 'err:'+e;}})()";
    }

    private void openAppSettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            showBubble("⚙ En ajustes: Permisos → Cámara / Cámaras del visor → Permitir. "
                    + "Ruta Horizon: Ajustes → Privacidad y seguridad → Permisos de "
                    + "aplicaciones → Cámaras del visor → Musse. Luego vuelve y toca 📷.", 14000);
        } catch (Exception e) {
            showBubble("⚙ No pude abrir ajustes. Ruta: Ajustes → Privacidad y seguridad → "
                    + "Permisos de aplicaciones → Cámaras del visor → Musse → Permitir.", 14000);
        }
    }

    private void cycleVoiceMode() {
        if (callActive || callStarting) { hangupCall(); return; }
        int m = voice.getMode();
        chooseVoiceMode(m == VoiceEngine.MODE_WAKE
                ? VoiceEngine.MODE_OFF : VoiceEngine.MODE_WAKE);
    }

    /** 🎙 verde: dictado de texto de una frase; tocar otra vez lo termina. */
    private void toggleDictation() {
        if (callActive || callStarting) {
            showBubble("Estás en llamada 📞. Cuelga para dictar texto.", 5000);
            return;
        }
        if (dictating) { voice.finishDictation(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putInt("voiceMode", VoiceEngine.MODE_WAKE).apply();
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    REQ_AUDIO_VOICE);
            showBubble("Acepta el micro y toca 🎙 otra vez para dictar.", 6000);
            return;
        }
        dictating = true;
        voice.setPaused(false);
        voice.setMode(VoiceEngine.MODE_DICTATE);
        fairy.setState(AvatarView.STATE_DICTATING);
        micStatus.setText("● Dictando texto… toca 🎙 para terminar");
        showBubble("🎙 Dicta tu mensaje…", 6000);
        refreshVoiceButtons();
    }

    /** Bocadillo efimero: aparece junto a la hada y se va solo. */
    private void showBubble(String text, long millis) {
        if (text == null || text.isEmpty()) return;
        if (cameraMode) { setCamStatus(text); return; }
        if (subsMode == 1 && subtitle != null) {
            // Permanente: globito debajo y Musse se desplaza hacia arriba
            showSubtitle(text);
            return;
        }
        if (subsMode == 2) return; // apagado
        showTranscriptDirect(text, millis);
    }

    /** Píldora estilo Horizon OS: translúcida oscura, borde sutil, texto claro. */
    private Button horizonButton(String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(190, 32, 32, 38));
        bg.setCornerRadius(dp(28));
        bg.setStroke(dp(1), Color.argb(90, 255, 255, 255));
        b.setBackground(bg);
        b.setMinHeight(dp(52));
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(52));
        lp.setMargins(dp(4), dp(2), dp(4), dp(2));
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private Button modeButton(String text, View.OnClickListener click) {
        return horizonButton(text, click);
    }

    private void modeButtonOld(String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(16);
        b.setTextColor(FG);
        b.setBackgroundColor(Color.argb(170, 0x2A, 0x1E, 0x24));
        b.setMinHeight(dp(52));
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(52));
        lp.setMargins(dp(6), dp(2), dp(6), dp(2));
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
    }

    private void setFairyMode(boolean on) {
        fairyMode = on;
        applyFairyMode();
    }

    private void applyFairyMode() {
        fairyLayer.setVisibility(fairyMode ? View.VISIBLE : View.GONE);
        panelLayer.setVisibility(fairyMode ? View.GONE : View.VISIBLE);
        fairyToggle.setText("✦");
        fairyToggle.setContentDescription("Volver a Musse");
        if (voice.isPaused() && pendingAudio == null && !dictating) {
            voice.setPaused(false);
        }
        updateMicStatus();
    }

    // ------------------------------------------------------------------ voz

    private void chooseVoiceMode(int mode) {
        if (mode != VoiceEngine.MODE_OFF
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putInt("voiceMode", mode).apply();
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    REQ_AUDIO_VOICE);
            return;
        }
        prefs.edit().putInt("voiceMode", mode).apply();
        if (voice.isPaused()) voice.setPaused(false);
        voice.setMode(mode);
        refreshVoiceButtons();
        updateMicStatus();
    }

    private void refreshVoiceButtons() {
        int m = voice.getMode();
        int idle = Color.argb(170, 0x2A, 0x1E, 0x24);
        if (btnOff != null) btnOff.setAlpha(m == VoiceEngine.MODE_OFF && !callActive ? 1f : 0.65f);
        if (btnWake != null) btnWake.setAlpha(m == VoiceEngine.MODE_WAKE ? 1f : 0.65f);
        if (btnOpen != null) {
            btnOpen.setText(callActive || callStarting ? "📞 Colgar" : "📞 Llamar");
            btnOpen.setAlpha(1f);
        }
        if (micCycle != null) {
            micCycle.setText(callActive ? "📞 En llamada"
                    : callStarting ? "📞 Llamando…"
                    : m == VoiceEngine.MODE_WAKE ? "✦ Ei, Musse" : "🔇");
        }
        if (btnHangup != null) {
            btnHangup.setVisibility(callActive || callStarting ? View.VISIBLE : View.GONE);
            GradientDrawable hg = new GradientDrawable();
            hg.setColor(Color.argb(220, 0xC0, 0x39, 0x2B));
            hg.setCornerRadius(dp(24));
            btnHangup.setBackground(hg);
        }
        refreshHorizonButtons();
        if (btnDictate != null) {
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(dictating ? RED : GREEN);
            btnDictate.setBackground(dg);
        }
    }

    private void updateMicStatus() {
        if (micStatus == null) return;
        String s;
        int fairyState;
        if (callActive) {
            s = "● En llamada con Musse 📞";
            if (subsMode == 1 && subtitle != null
                    && subtitle.getVisibility() != View.VISIBLE)
                showSubtitle("Musse está hablando\u2026");
            fairyState = AvatarView.STATE_DICTATING;
        } else if (callStarting) {
            s = "● Activando llamada…";
            fairyState = AvatarView.STATE_SENDING;
        } else if (dictating) {
            s = "● Dictando texto…";
            fairyState = AvatarView.STATE_DICTATING;
        } else switch (voice.getMode()) {
            case VoiceEngine.MODE_WAKE:
                s = "● Di «Ei, Musse» y te llamo";
                fairyState = AvatarView.STATE_WAKE_WAIT;
                break;
            default:
                s = "○ Micro apagado";
                fairyState = AvatarView.STATE_IDLE;
        }
        micStatus.setText(s);
        if (cameraMode) {
            fairy.setVisibility(View.GONE);
            btnHangup.setVisibility(View.GONE);
            return;
        }
        fairy.setState(fairyState);
        refreshVoiceButtons();
    }

    @Override public void onModelProgress(String msg, int percent) {
        if (msg != null && !msg.isEmpty()) showBubble(msg, 8000);
    }

    @Override public void onListeningState(String state) {
        // hangup-unavailable: la llamada manda en el micro; queda el botón.
        updateMicStatus();
    }

    @Override public void onWake() {
        fairy.flash();
        showBubble("✦ ¡Te he oído! Te llamo…", 6000);
        try {
            ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 55);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 160);
            ui.postDelayed(tone::release, 400);
        } catch (Exception ignored) {}
        startCall();
    }

    @Override public void onCameraPhrase() {
        fairy.flash();
        captureAndAsk();
    }

    @Override public void onHangupPhrase() {
        showBubble("✦ Cuelgo la llamada.", 5000);
        hangupCall();
    }

    @Override public void onPartial(String text) {
        if (cameraMode) {
            if (camHint != null) camHint.setText("«" + text + "…»");
        } else if (dictating) showBubble("«" + text + "…»", 6000);
    }

    @Override public void onFinal(String text) {
        if (cameraMode) {
            // Silencio tras la pregunta (o ⏹): para el clip y lo envía,
            // sin salir del modo cámara.
            finishClip(text == null ? "" : text);
            return;
        }
        dictating = false;
        // Tras dictar, vuelve a escuchar «Ei, Musse» si estaba activado
        if (prefs.getInt("voiceMode", VoiceEngine.MODE_OFF) == VoiceEngine.MODE_WAKE
                && !callActive) {
            voice.setMode(VoiceEngine.MODE_WAKE);
        } else {
            voice.setMode(VoiceEngine.MODE_OFF);
        }
        if (text == null || text.trim().isEmpty()) {
            showBubble("No te he oído dictar nada 🎙", 5000);
            updateMicStatus();
            return;
        }
        pendingText = text.trim();
        showBubble("«" + pendingText + "»", 6000);
        btnInsert.setVisibility(View.VISIBLE);
        btnCopy.setVisibility(View.VISIBLE);
        insertPending(true);
        updateMicStatus();
    }

    @Override public void onLevel(float level) {
        fairy.setLevel(level);
    }

    @Override public void onError(String msg) {
        dictating = false;
        showBubble(msg, 8000);
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        updateMicStatus();
    }

    // ------------------------------------------- llamada de voz web (muse.ai)

    private void toggleCall() {
        if (callActive || callStarting) hangupCall();
        else startCall();
    }

    /**
     * Activa la llamada de voz de Muse pulsando por JS su botón en la web
     * del WebView. Mejor esfuerzo verificable: busca botones visibles por
     * aria-label/título/texto/testid (voice call / llamada de voz / call /
     * llamada / hablar), excluyendo colgar, silenciar, enviar y adjuntar.
     * Reintenta unos segundos por si la página aún carga o pide login; si
     * no lo encuentra, lo dice y deja el panel para tocarlo a mano. El
     * permiso de micro del WebView se concede en onPermissionRequest.
     */
    private void startCall() {
        if (callActive || callStarting) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putInt("voiceMode", VoiceEngine.MODE_WAKE).apply();
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    REQ_AUDIO_VOICE);
            showBubble("Acepta el micro y di «Ei, Musse» otra vez para llamarte.", 7000);
            voice.setMode(VoiceEngine.MODE_WAKE);
            return;
        }
        dictating = false;
        callStarting = true;
        voice.setMode(VoiceEngine.MODE_OFF); // libera el micro para la web
        updateMicStatus();
        showBubble("📞 Activando llamada de voz…", 8000);
        final long deadline = System.currentTimeMillis() + 25000;
        if (callPoll != null) ui.removeCallbacks(callPoll);
        callPoll = new Runnable() {
            @Override public void run() {
                web.evaluateJavascript(callButtonJs(true), value -> {
                    String v = value == null ? "" : value;
                    if (v.contains("clicked") || v.contains("already")) {
                        // La web pedirá el micro: onPermissionRequest marca
                        // callActive y arranca la vigilancia de «cuelga».
                        ui.postDelayed(() -> {
                            if (callStarting && !callActive) {
                                callStarting = false;
                                callActive = true;
                                startHangupWatch();
                                showBubble("📞 En llamada. Di «cuelga» o toca ✕ para colgar.", 8000); tryIsolateWebAvatar(); startCaptionPoll();
                                updateMicStatus();
                            }
                        }, 4000);
                        return;
                    }
                    if (System.currentTimeMillis() < deadline && callStarting) {
                        ui.postDelayed(this, 2000);
                    } else if (callStarting) {
                        callStarting = false;
                        showBubble("No encuentro el botón de llamada en la web. "
                                + "Abre ▦ Panel, inicia sesión si hace falta y toca "
                                + "el botón de llamada de voz; luego vuelve a Musse ✦.", 12000);
                        restoreWake();
                        updateMicStatus();
                    }
                });
            }
        };
        ui.post(callPoll);
    }

    private void hangupCall() {
        if (callPoll != null) ui.removeCallbacks(callPoll);
        callStarting = false;
        boolean was = callActive;
        callActive = false;
        voice.setMode(VoiceEngine.MODE_OFF);
        web.evaluateJavascript(callButtonJs(false), value -> {
            String v = value == null ? "" : value;
            if (was && !v.contains("clicked")) {
                showBubble("No he encontrado el botón de colgar en la web: "
                        + "abre ▦ Panel y cuelga desde ahí.", 9000);
            } else {
                showBubble("📞 Llamada terminada. Di «Ei, Musse» para otra.", 6000);
            }
        });
        restoreWake();
        updateMicStatus();
    }

    private void startHangupWatch() {
        // Mejor esfuerzo: Android da prioridad de micro a la llamada web,
        // así que Vosk puede oír silencio. El botón 📞 siempre cuelga.
        ui.postDelayed(() -> {
            if (callActive) voice.setMode(VoiceEngine.MODE_HANGUP);
        }, 1500);
    }

    private void restoreWake() {
        if (!callActive && !dictating
                && prefs.getInt("voiceMode", VoiceEngine.MODE_OFF)
                        == VoiceEngine.MODE_WAKE) {
            voice.setPaused(false);
            voice.setMode(VoiceEngine.MODE_WAKE);
        }
    }

    /** JS: pulsa el botón de iniciar (start=true) o colgar (false) llamada. */
    private String callButtonJs(boolean start) {
        return "(function(){try{"
            + "var els=document.querySelectorAll('button,[role=\"button\"]');"
            + "var best=null,bestScore=0;"
            + "for(var i=0;i<els.length;i++){var e=els[i];"
            + "var r=e.getBoundingClientRect();"
            + "if(r.width<8||r.height<8||e.disabled)continue;"
            + "var cs=getComputedStyle(e);"
            + "if(cs.visibility==='hidden'||cs.display==='none')continue;"
            + "var l=((e.getAttribute('aria-label')||'')+' '+(e.title||'')+' '"
            + "+(e.getAttribute('data-testid')||'')+' '+(e.innerText||''))"
            + ".toLowerCase().replace(/\\s+/g,' ');"
            + "var score=0;"
            + (start
                ? "if(/end call|hang ?up|colgar|finalizar|terminar llamada|disconnect|mute|silenciar|send|enviar|attach|adjuntar|dictat|microphone|micr/.test(l))continue;"
                  + "if(l.indexOf('voice call')>=0||l.indexOf('llamada de voz')>=0)score=100;"
                  + "else if(l.indexOf('start call')>=0||l.indexOf('iniciar llamada')>=0||l.indexOf('llamar')>=0)score=90;"
                  + "else if(/\\bcall\\b/.test(l)||l.indexOf('llamada')>=0)score=70;"
                  + "else if(l.indexOf('talk')>=0||l.indexOf('hablar')>=0)score=50;"
                  + "else if(l.indexOf('voice')>=0||l.indexOf('voz')>=0)score=40;"
                : "if(/mute|silenciar|send|enviar/.test(l))continue;"
                  + "if(l.indexOf('end call')>=0||l.indexOf('hang up')>=0||l.indexOf('hangup')>=0||l.indexOf('colgar')>=0)score=100;"
                  + "else if(l.indexOf('finalizar llamada')>=0||l.indexOf('terminar llamada')>=0||l.indexOf('disconnect')>=0||l.indexOf('desconectar')>=0)score=90;"
                  + "else if(l.indexOf('end')>=0&&(l.indexOf('call')>=0||l.indexOf('llamada')>=0))score=80;")
            + "if(score>bestScore){bestScore=score;best=e;}}"
            + "if(best&&bestScore>=40){best.click();return 'clicked:'+bestScore;}"
            + "return 'notfound';}catch(e){return 'err';}})()";
    }

    // ------------------------------------------------- dictado -> compositor

    private void insertPending(boolean fromVoice) {
        if (pendingText == null || pendingText.isEmpty()) return;
        String text = pendingText;
        String js = "(function(){try{"
                + "var els=document.querySelectorAll('textarea,[contenteditable=\"true\"]');"
                + "var el=null;"
                + "for(var i=els.length-1;i>=0;i--){var r=els[i].getBoundingClientRect();"
                + "if(r.width>80&&r.height>10){el=els[i];break;}}"
                + "if(!el)return 'no';"
                + "el.focus();"
                + "var ok=document.execCommand&&document.execCommand('insertText',false,"
                + JSONObject.quote(text) + ");"
                + "if(!ok){if(el.tagName==='TEXTAREA'||el.tagName==='INPUT'){"
                + "var s=Object.getOwnPropertyDescriptor(Object.getPrototypeOf(el),'value');"
                + "var v=(el.value?el.value+' ':'')+" + JSONObject.quote(text) + ";"
                + "if(s&&s.set)s.set.call(el,v);else el.value=v;"
                + "el.dispatchEvent(new Event('input',{bubbles:true}));}"
                + "else{el.textContent=(el.textContent?el.textContent+' ':'')+"
                + JSONObject.quote(text) + ";"
                + "el.dispatchEvent(new InputEvent('input',{bubbles:true}));}}"
                + "return 'ok';}catch(e){return 'err';}})()";
        web.evaluateJavascript(js, value -> {
            if (value != null && value.contains("ok")) {
                showBubble("«" + text + "»  ✓", 5000);
                if (autoSendBox.isChecked()) startSendCountdown();
            } else {
                showBubble("«" + text + "»\nNo encuentro el cuadro de texto: abre el panel ▦ e inserta o copia.", 9000);
            }
        });
    }

    private void startSendCountdown() {
        cancelCountdown();
        fairy.setState(AvatarView.STATE_SENDING);
        btnCancelSend.setVisibility(View.VISIBLE);
        showBubble(transcript.getText() + "\nEnviando en 2 s…", 4000);
        sendCountdown = () -> {
            btnCancelSend.setVisibility(View.GONE);
            sendInWeb();
            pendingText = "";
            btnInsert.setVisibility(View.GONE);
            btnCopy.setVisibility(View.GONE);
            updateMicStatus();
        };
        ui.postDelayed(sendCountdown, 2000);
    }

    private void cancelCountdown() {
        if (sendCountdown != null) {
            ui.removeCallbacks(sendCountdown);
            sendCountdown = null;
        }
        if (btnCancelSend != null) btnCancelSend.setVisibility(View.GONE);
    }

    private void sendInWeb() {
        String js = "(function(){try{"
                + "var btns=document.querySelectorAll('button');"
                + "for(var i=btns.length-1;i>=0;i--){"
                + "var l=(btns[i].getAttribute('aria-label')||'').toLowerCase();"
                + "if((l.indexOf('send')>=0||l.indexOf('enviar')>=0)&&!btns[i].disabled)"
                + "{btns[i].click();return 'btn';}}"
                + "var el=document.activeElement;"
                + "if(el){['keydown','keyup'].forEach(function(t){"
                + "el.dispatchEvent(new KeyboardEvent(t,{key:'Enter',code:'Enter',"
                + "keyCode:13,which:13,bubbles:true}));});return 'enter';}"
                + "return 'no';}catch(e){return 'err';}})()";
        web.evaluateJavascript(js, value -> {
            if (value == null || value.contains("no") || value.contains("err")) {
                showBubble("No he podido enviarlo yo: abre el panel ▦ y pulsa enviar.", 8000);
            } else {
                showBubble("✦ Enviado. Pensando…", 12000);
                watchForReply();
            }
        });
    }

    /**
     * Mejor esfuerzo: tras enviar, mira si aparece una respuesta nueva en
     * la propia web (tu sesión, en tu visor) y la resume en el bocadillo.
     * Si la estructura de la web no se reconoce, no pasa nada: la respuesta
     * completa sigue en el panel.
     */
    private void watchForReply() {
        if (replyPoll != null) ui.removeCallbacks(replyPoll);
        final long deadline = System.currentTimeMillis() + 90000;
        replyPoll = new Runnable() {
            @Override public void run() {
                String js = "(function(){try{"
                        + "var sels=['[data-message-author-role=\"assistant\"]',"
                        + "'[data-testid*=\"assistant\"]','[class*=\"assistant\"]'];"
                        + "for(var k=0;k<sels.length;k++){var els=document.querySelectorAll(sels[k]);"
                        + "for(var i=els.length-1;i>=0;i--){var t=(els[i].innerText||'').trim();"
                        + "if(t.length>2)return t.substring(0,400);}}"
                        + "return '';}catch(e){return '';}})()";
                web.evaluateJavascript(js, value -> {
                    String t = "";
                    try {
                        if (value != null && !"null".equals(value)) {
                            t = new JSONObject("{\"v\":" + value + "}").getString("v").trim();
                        }
                    } catch (Exception ignored) {}
                    if (!t.isEmpty() && !t.equals(replyBaseline)) {
                        replyBaseline = t;
                        String brief = t.length() > 160 ? t.substring(0, 160) + "…" : t;
                        showBubble(brief, 14000);
                        return;
                    }
                    if (System.currentTimeMillis() < deadline) ui.postDelayed(this, 3000);
                });
            }
        };
        ui.postDelayed(replyPoll, 3000);
    }

    private void copyPending() {
        if (pendingText == null || pendingText.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("dictado Musse", pendingText));
        Toast.makeText(this, "Dictado copiado", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------- v1: panel

    private Button barButton(String glyph, String desc, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(glyph);
        b.setTextSize(26);
        b.setTextColor(FG);
        b.setContentDescription(desc);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setMinWidth(dp(64));
        b.setMinHeight(dp(56));
        b.setOnClickListener(click);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(72), dp(56)));
        return b;
    }

    private LinearLayout buildErrorBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(BG_PANEL);
        box.setPadding(dp(32), dp(32), dp(32), dp(32));
        TextView t = new TextView(this);
        t.setText("No se ha podido cargar Muse");
        t.setTextColor(FG);
        t.setTextSize(26);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView s = new TextView(this);
        s.setText("Comprueba la conexión wifi del visor e inténtalo de nuevo.\n"
                + "Si el problema es el inicio de sesión, ábrelo en el navegador de Quest.");
        s.setTextColor(MUTED);
        s.setTextSize(17);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, dp(16), 0, dp(28));
        box.addView(s);
        Button retry = bigButton("Reintentar");
        retry.setOnClickListener(v -> {
            hideError();
            String url = web.getUrl();
            web.loadUrl(url != null ? url : HOME);
        });
        box.addView(retry);
        Button browser = bigButton("Abrir en el navegador");
        browser.setOnClickListener(v -> openInBrowser());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(360), dp(64));
        lp.topMargin = dp(16);
        browser.setLayoutParams(lp);
        box.addView(browser);
        return box;
    }

    private Button bigButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(19);
        b.setTextColor(FG);
        b.setBackgroundColor(RED);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(360), dp(64)));
        return b;
    }

    private void hideError() {
        if (errorBox != null) errorBox.setVisibility(View.GONE);
    }

    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSafeBrowsingEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        // User-agent honesto: no se falsea para saltar políticas de login.

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri uri = req.getUrl();
                String scheme = uri.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) return false;
                try {
                    Intent intent;
                    if ("intent".equals(scheme)) {
                        intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                    } else {
                        intent = new Intent(Intent.ACTION_VIEW, uri);
                    }
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this,
                            "No hay ninguna app para abrir ese enlace", Toast.LENGTH_SHORT).show();
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                hideError();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) {
                    progress.setVisibility(View.INVISIBLE);
                    errorBox.setVisibility(View.VISIBLE);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.INVISIBLE : View.VISIBLE);
            }

            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                boolean trusted = isMuseOrigin(request.getOrigin());
                boolean audioOnly = true;
                boolean wantsAudio = false;
                for (String r : request.getResources()) {
                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) wantsAudio = true;
                    else audioOnly = false;
                }
                if (!trusted || !audioOnly || !wantsAudio) {
                    request.deny();
                    return;
                }
                // La web pide el micro: es la llamada de voz. Se concede
                // (solo origen muse.ai, solo audio) y se marca en llamada.
                voice.setMode(VoiceEngine.MODE_OFF);
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    request.grant(request.getResources());
                    callStarting = false;
                    callActive = true;
                    showBubble("📞 En llamada. Di «cuelga» o toca ✕ para colgar.", 8000); tryIsolateWebAvatar(); startCaptionPoll();
                    startHangupWatch();
                    updateMicStatus();
                } else {
                    pendingAudio = request;
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                            REQ_AUDIO_WEB);
                }
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingAudio == request) pendingAudio = null;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent intent;
                try {
                    intent = params.createIntent();
                } catch (Exception e) {
                    intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                }
                try {
                    startActivityForResult(intent, REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    Toast.makeText(MainActivity.this,
                            "No hay selector de archivos disponible", Toast.LENGTH_SHORT).show();
                    return false;
                }
                return true;
            }
        });

        web.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String disposition,
                                        String mime, long length) {
                try {
                    String name = URLUtil.guessFileName(url, disposition, mime);
                    name = name.replaceAll("[^A-Za-z0-9._-]", "_");
                    if (name.isEmpty() || name.startsWith(".")) name = "descarga-" + name;
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                    req.setMimeType(mime);
                    req.addRequestHeader("User-Agent", userAgent);
                    String cookie = CookieManager.getInstance().getCookie(url);
                    if (cookie != null) req.addRequestHeader("Cookie", cookie);
                    req.setTitle(name);
                    req.setNotificationVisibility(
                            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS, name);
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    dm.enqueue(req);
                    Toast.makeText(MainActivity.this,
                            "Descargando " + name, Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this,
                            "No se ha podido iniciar la descarga", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private boolean isMuseOrigin(Uri origin) {
        try {
            if (origin == null || !"https".equals(origin.getScheme())) return false;
            String host = new URI(origin.toString()).getHost();
            return host != null && (host.equals("muse.ai") || host.endsWith(".muse.ai"));
        } catch (Exception e) {
            return false;
        }
    }


    // ===== Fallback MediaProjection (Skarred Ghost / Julian Triveri) =====
    // Captura la pantalla MR (passthrough + virtuales), recorta el centro
    // limpio (HUD en periferia no contamina) y envía fotogramas al chat.
    // Pegas: imagen con virtuales, puede impedir grabación Horizon.
    private void requestProjection() {
        try {
            android.media.projection.MediaProjectionManager mpm =
                (android.media.projection.MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION);
        } catch (Exception e) { showBubble("🖥 MediaProjection no disponible: " + e.getMessage(), 8000); }
    }
    private void startProjection(int result, Intent data) {
        try {
            Intent svc = new Intent(this, ProjectionService.class);
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
            android.media.projection.MediaProjectionManager mpm =
                (android.media.projection.MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            mediaProjection = mpm.getMediaProjection(result, data);
            projectionMode = true; pendingCamera = false;
            if (btnProjection != null) btnProjection.setVisibility(View.GONE);
            if (btnCamSettings != null) btnCamSettings.setVisibility(View.GONE);
            showBubble("🖥 Pantalla MR compartida: centro limpio, HUD en periferia.", 6000);
            if (cameraMode) { clipRecording = false; startClip(); } else enterCameraMode();
        } catch (Exception e) { showBubble("🖥 Falló MediaProjection: " + e.getMessage(), 9000); }
    }
    private void startProjectionClip() {
        projectionFrames.clear();
        try {
            if (projectionReader == null) {
                projectionThread = new android.os.HandlerThread("musse-projection");
                projectionThread.start();
                projectionReader = android.media.ImageReader.newInstance(1024, 1024,
                    android.graphics.PixelFormat.RGBA_8888, 2);
                virtualDisplay = mediaProjection.createVirtualDisplay("MusseMR", 1024, 1024, 320,
                    android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    projectionReader.getSurface(), null, new Handler(projectionThread.getLooper()));
            }
        } catch (Exception e) { setCamStatus("🖥 No pude crear la captura de pantalla: " + e.getMessage()); return; }
        clipRecording = true; clipSending = false; clipStartMs = System.currentTimeMillis();
        startRecTimer();
        if (!callActive && !callStarting && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            voice.setQuestionWav(questionWav); voice.setPaused(false); voice.setMode(VoiceEngine.MODE_QUESTION);
        }
        projectionGrab = new Runnable() { @Override public void run() {
            if (!cameraMode || !clipRecording || !projectionMode) return;
            grabProjectionFrame();
            ui.postDelayed(this, 900);
        }};
        ui.post(projectionGrab);
    }
    private void grabProjectionFrame() {
        new Thread(() -> {
            try {
                android.media.Image img = projectionReader.acquireLatestImage();
                if (img == null) return;
                android.media.Image.Plane plane = img.getPlanes()[0];
                java.nio.ByteBuffer buf = plane.getBuffer();
                int ps = plane.getPixelStride(), rs = plane.getRowStride();
                android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                    rs / ps, img.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
                bmp.copyPixelsFromBuffer(buf); img.close();
                // Recorte centro limpio 75%: fuera HUD periférico
                int cw = bmp.getWidth() * 3 / 4, ch = bmp.getHeight() * 3 / 4;
                android.graphics.Bitmap crop = android.graphics.Bitmap.createBitmap(
                    bmp, (bmp.getWidth()-cw)/2, (bmp.getHeight()-ch)/2, cw, ch);
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                crop.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out);
                synchronized (projectionFrames) {
                    if (projectionFrames.size() >= 6) projectionFrames.remove(0);
                    projectionFrames.add(out.toByteArray());
                }
            } catch (Exception ignored) {}
        }, "musse-grab").start();
    }
    private void stopProjectionGrab() { if (projectionGrab != null) ui.removeCallbacks(projectionGrab); }
    private void stopProjectionCapture() {
        stopProjectionGrab();
        // La proyección sigue viva para el siguiente clip; se libera al salir del todo en onDestroy
    }
    private void releaseProjection() {
        stopProjectionGrab();
        try { if (virtualDisplay != null) virtualDisplay.release(); } catch (Exception ignored) {}
        try { if (projectionReader != null) projectionReader.close(); } catch (Exception ignored) {}
        try { if (mediaProjection != null) mediaProjection.stop(); } catch (Exception ignored) {}
        virtualDisplay = null; projectionReader = null; mediaProjection = null; projectionMode = false;
        try { stopService(new Intent(this, ProjectionService.class)); } catch (Exception ignored) {}
    }

    private void openInBrowser() {
        String url = web.getUrl();
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            url = HOME;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No se ha encontrado el navegador", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        boolean granted = results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED;
        if (code == REQ_AUDIO_WEB && pendingAudio != null) {
            if (granted) {
                pendingAudio.grant(pendingAudio.getResources());
                callStarting = false;
                callActive = true;
                startHangupWatch();
            } else {
                pendingAudio.deny();
                callStarting = false;
                restoreWake();
            }
            updateMicStatus();
            pendingAudio = null;
        } else if (code == REQ_CAMERA) {
            boolean any = false;
            for (int r : results) if (r == PackageManager.PERMISSION_GRANTED) any = true;
            if (any) {
                captureAndAsk();
            } else if (camPermStage == 0) {
                camPermStage = 1;
                showBubble("📷 Ese no salió. Pruebo con el permiso de cámara estándar…", 6000);
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            } else {
                pendingCamera = true;
                if (btnCamSettings != null) { btnCamSettings.setVisibility(View.VISIBLE); btnCamSettings.bringToFront(); }
                if (btnProjection != null) { btnProjection.setVisibility(View.VISIBLE); btnProjection.bringToFront(); }
                showBubble("📷 Sin permiso oficial: toca «⚙ Abrir ajustes» o el plan B «Compartir pantalla» (MediaProjection). "
                        + "y concede Cámara / Cámaras del visor. Ruta: Ajustes → Privacidad "
                        + "y seguridad → Permisos de aplicaciones → Cámaras del visor → Musse. "
                        + "SideQuest no concede este permiso.", 16000);
            }
        } else if (code == REQ_AUDIO_VOICE) {
            if (granted) {
                int mode = prefs.getInt("voiceMode", VoiceEngine.MODE_WAKE);
                voice.setMode(mode);
            } else {
                prefs.edit().putInt("voiceMode", VoiceEngine.MODE_OFF).apply();
                Toast.makeText(this, "Sin permiso de micro no puedo escucharte",
                        Toast.LENGTH_LONG).show();
            }
            refreshVoiceButtons();
            updateMicStatus();
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQ_PROJECTION) {
            if (result == RESULT_OK && data != null) startProjection(result, data);
            else showBubble("🖥 Sin compartir pantalla no hay plan B de cámara.", 7000);
        } else if (code == REQ_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(
                    WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCallback = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (cameraMode) {
            exitCameraMode();
        } else if (errorBox.getVisibility() == View.VISIBLE) {
            hideError();
        } else if (web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onPause() {
        if (cameraMode && clipRecorder != null) clipRecorder.discard();
        CookieManager.getInstance().flush();
        cancelCountdown();
        if (!callActive) voice.setPaused(true);
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        if (pendingCamera
                && (checkSelfPermission(PERM_HEADSET_CAMERA) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)) {
            if (btnCamSettings != null) btnCamSettings.setVisibility(View.GONE);
            captureAndAsk();
        }
        if (pendingAudio == null && !callActive) voice.setPaused(false);
        updateMicStatus();
    }

    @Override
    protected void onDestroy() {
        if (clipRecorder != null) clipRecorder.discard();
        releaseProjection();
        cancelCountdown();
        voice.shutdown();
        if (web != null) {
            ViewGroup parent = (ViewGroup) web.getParent();
            if (parent != null) parent.removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }
}
