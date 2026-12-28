package com.nokoding.deck;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** 2.47: the small line icons of the Bluetooth tile. Paths are made once in a 24 by 24 box and drawn scaled. */
final class BtIcons {
    private final Path[] paths = new Path[6];
    private final Paint line = Ui.stroke(1);

    BtIcons() {
        for (int i = 0; i < paths.length; i++) paths[i] = new Path();
        Path p = paths[BtPlan.HEADPHONES];
        p.moveTo(4, 16); p.lineTo(4, 12); p.cubicTo(4, 2, 20, 2, 20, 12); p.lineTo(20, 16);
        p.addRect(3, 14, 8, 21, Path.Direction.CW); p.addRect(16, 14, 21, 21, Path.Direction.CW);
        p = paths[BtPlan.SPEAKER];
        p.addRect(5, 2, 19, 22, Path.Direction.CW); p.addCircle(12, 15, 4, Path.Direction.CW); p.addCircle(12, 6.5f, 1.3f, Path.Direction.CW);
        p = paths[BtPlan.GAMEPAD];
        p.moveTo(7, 7); p.lineTo(17, 7); p.cubicTo(22, 7, 24, 19, 20, 19); p.cubicTo(17, 19, 17, 15, 15, 15); p.lineTo(9, 15);
        p.cubicTo(7, 15, 7, 19, 4, 19); p.cubicTo(0, 19, 2, 7, 7, 7); p.close();
        p.moveTo(5.5f, 11); p.lineTo(9.5f, 11); p.moveTo(7.5f, 9); p.lineTo(7.5f, 13); p.addCircle(16.5f, 11, 1.2f, Path.Direction.CW);
        p = paths[BtPlan.REMOTE];
        p.addRoundRect(8, 1, 16, 23, 4, 4, Path.Direction.CW); p.addCircle(12, 7, 2.4f, Path.Direction.CW);
        p.moveTo(10.5f, 13); p.lineTo(13.5f, 13); p.moveTo(10.5f, 17); p.lineTo(13.5f, 17);
        p = paths[BtPlan.KEYBOARD];
        p.addRect(1, 6, 23, 18, Path.Direction.CW);
        for (int x = 5; x <= 19; x += 4) { p.moveTo(x - 0.8f, 10); p.lineTo(x + 0.8f, 10); }
        p.moveTo(7, 14); p.lineTo(17, 14);
        p = paths[BtPlan.OTHER];   // the Bluetooth sign
        p.moveTo(6, 7); p.lineTo(18, 17); p.lineTo(12, 22); p.lineTo(12, 2); p.lineTo(18, 7); p.lineTo(6, 17);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
    }

    /** Draws the icons in a row that ends at right (or starts at it when mirrored), middle at cy. */
    void draw(Canvas c, int[] kinds, float right, float cy, float size, boolean mirrored, int color) {
        line.setColor(color);
        line.setStrokeWidth(1.8f);   // in the icon's own 24 unit box
        float step = size * 1.3f, scale = size / 24f;
        for (int i = 0; i < kinds.length; i++) {
            int k = kinds[i] >= 0 && kinds[i] < paths.length ? kinds[i] : BtPlan.OTHER;
            float x = mirrored ? right + i * step : right - size - (kinds.length - 1 - i) * step;
            c.save();
            c.translate(x, cy - size / 2f);
            c.scale(scale, scale);
            c.drawPath(paths[k], line);
            c.restore();
        }
    }
}
