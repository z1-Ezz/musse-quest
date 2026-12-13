package es.z.mussequest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Retícula del modo cámara (v3.2), como las gafas inteligentes de Meta:
 * marco 4:3 (la cámara passthrough graba 1280x960) con esquinas marcadas
 * que delimita exactamente qué entra en el clip. Fuera del marco, un
 * velo oscuro suave indica qué queda fuera. Sin avatar ni interfaz extra.
 */
public class ReticleView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF();

    public ReticleView(Context ctx) {
        super(ctx);
        setContentDescription("Retícula de cámara: lo que entra en el marco es lo que Musse ve");
    }

    /** Rectángulo del marco en coordenadas de la vista (para referencia). */
    public RectF frameRect() { return frame; }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        float fw = w * 0.985f; // v3.4 retícula a todo el perímetro
        float fh = fw * 3f / 4f; // 4:3, igual que el clip 1280x960
        if (fh > h * 0.94f) { fh = h * 0.94f; fw = Math.min(w*0.985f, fh * 4f / 3f); }
        float left = (w - fw) / 2f;
        float top = (h - fh) / 2f;
        frame.set(left, top, left + fw, top + fh);

        // Velo fuera del marco: lo que queda fuera del clip
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(110, 0, 0, 0));
        c.drawRect(0, 0, w, frame.top, paint);
        c.drawRect(0, frame.bottom, w, h, paint);
        c.drawRect(0, frame.top, frame.left, frame.bottom, paint);
        c.drawRect(frame.right, frame.top, w, frame.bottom, paint);

        // Borde fino del encuadre
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(Color.argb(160, 255, 255, 255));
        c.drawRect(frame, paint);

        // Esquinas gruesas estilo gafas inteligentes
        float len = Math.min(fw, fh) * 0.16f;
        paint.setStrokeWidth(7f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(Color.WHITE);
        // superior izquierda
        c.drawLine(frame.left, frame.top + len, frame.left, frame.top, paint);
        c.drawLine(frame.left, frame.top, frame.left + len, frame.top, paint);
        // superior derecha
        c.drawLine(frame.right - len, frame.top, frame.right, frame.top, paint);
        c.drawLine(frame.right, frame.top, frame.right, frame.top + len, paint);
        // inferior izquierda
        c.drawLine(frame.left, frame.bottom - len, frame.left, frame.bottom, paint);
        c.drawLine(frame.left, frame.bottom, frame.left + len, frame.bottom, paint);
        // inferior derecha
        c.drawLine(frame.right - len, frame.bottom, frame.right, frame.bottom, paint);
        c.drawLine(frame.right, frame.bottom - len, frame.right, frame.bottom, paint);

        // Punto central discreto
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(200, 255, 92, 110));
        c.drawCircle(frame.centerX(), frame.centerY(), 5f, paint);
    }
}
