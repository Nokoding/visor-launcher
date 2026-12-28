package com.nokoding.deck;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** 2.46: draws one code digit as neon strokes (CodeDigits has the paths). Nothing is made while drawing. */
final class CodeArt {
    private final Paint[] layers = new Paint[CodeDigits.LAYER_WIDTH.length];
    private final Paint spark = Ui.fill();
    private final Path path = new Path();
    private final float[] pts = new float[CodeDigits.MAX_POINTS * 2];

    CodeArt() {
        for (int i = 0; i < layers.length; i++) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            layers[i] = p;
        }
    }

    /**
     * @param x     the left edge of the digit's box
     * @param scale pixels for one box unit
     * @param p     how much is drawn, 0 to 1
     * @param pulse 0 to 1, how much brighter the glow is now
     */
    void digit(Canvas c, int digit, float x, float y, float scale, float p, float pulse, float alpha, int accent) {
        if (p <= 0 || alpha <= 0) return;
        int strokes = CodeDigits.strokes(digit);
        for (int layer = 0; layer < layers.length; layer++) {
            Paint paint = layers[layer];
            boolean heart = layer == layers.length - 1, glow = layer < 2;
            float a = CodeDigits.LAYER_ALPHA[layer] / 255f * alpha;
            paint.setColor(Ui.alpha(heart ? 0xFFFFFFFF : accent, glow ? a * (1 + pulse) : a));
            paint.setStrokeWidth(CodeDigits.LAYER_WIDTH[layer] * scale * (glow ? 1 + 0.25f * pulse : 1));
            for (int k = 0; k < strokes; k++) {
                int n = CodeDigits.sample(digit, k, p, pts);
                if (n < 2) continue;
                path.rewind();
                path.moveTo(x + pts[0] * scale, y + pts[1] * scale);
                for (int i = 1; i < n; i++) path.lineTo(x + pts[i * 2] * scale, y + pts[i * 2 + 1] * scale);
                c.drawPath(path, paint);
            }
        }
        spark.setColor(Ui.alpha(0xFFFFFFFF, alpha));
        for (int k = 0; k < strokes; k++) {
            if (!CodeDigits.writing(digit, k, p)) continue;
            int n = CodeDigits.sample(digit, k, p, pts);
            if (n > 0) c.drawCircle(x + pts[n * 2 - 2] * scale, y + pts[n * 2 - 1] * scale, CodeDigits.SPARK_R * scale, spark);
        }
    }
}
