package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.23.1 stage 4: the clock fill math (bounds to cell, gap, squash clamp) and the font table. */
final class Tests231D {
    private Tests231D() {}

    static boolean inside(float l, float t, float r, float b, float[] m, float cx, float cy, float cw, float ch) {
        float x0 = l * m[0] + m[2], x1 = r * m[0] + m[2], y0 = t * m[1] + m[3], y1 = b * m[1] + m[3];
        float e = 0.01f;
        return x0 >= cx - e && x1 <= cx + cw + e && y0 >= cy - e && y1 <= cy + ch + e;
    }

    static void run() {
        section("2.23.1 clock fill: bounds to cell");
        float[] m = new float[4];
        // a digit path with a side bearing: tight bounds start at x 30, y -300 (above the baseline), 200 wide and 300 tall
        NoteScene.fitBounds(30, -300, 230, 0, 100, 50, 800, 440, m);
        check(inside(30, -300, 230, 0, m, 100, 50, 800, 440), "the tight bounds land inside the cell");
        float sx = m[0], sy = m[1];
        check(Math.abs(sy - 440f / 300f) < 1e-4f, "the tall side fills the cell height exactly");
        check(Math.abs(sx / sy - 2.2f) < 1e-3f, "the width is stretched up to the clamp (1 to 2.2) and no further: " + sx / sy);
        float left = 30 * m[0] + m[2], right = 230 * m[0] + m[2];
        check(Math.abs((left - 100) - (100 + 800 - right)) < 0.01f, "what is left over is shared evenly, so it is centred");
        // a wide cell that the digit can fill without hitting the clamp
        NoteScene.fitBounds(0, 0, 200, 300, 0, 0, 300, 300, m);
        check(Math.abs(m[0] - 1.5f) < 1e-4f && Math.abs(m[1] - 1f) < 1e-4f && Math.abs(m[2]) < 1e-3f && Math.abs(m[3]) < 1e-3f, "stretch that stays under the clamp fills the cell on both sides");
        // a cell taller than wide: the squash is clamped the other way
        NoteScene.fitBounds(0, 0, 300, 100, 0, 0, 100, 900, m);
        check(Math.abs(m[1] / m[0] - 2.2f) < 1e-3f && inside(0, 0, 300, 100, m, 0, 0, 100, 900), "squash is clamped the other way too");
        NoteScene.fitBounds(0, 0, 0, 100, 0, 0, 100, 100, m);
        check(m[0] == 0 && m[1] == 0, "a path with no width gives scale 0");
        NoteScene.fitBounds(0, 0, 100, 100, 0, 0, 0, 100, m);
        check(m[0] == 0 && m[1] == 0, "an empty cell gives scale 0");
        boolean ok = true;
        for (float w = 40; w <= 900; w += 37) for (float h = 40; h <= 900; h += 41) {
            NoteScene.fitBounds(12, -250, 190, 4, 7, 9, w, h, m);
            ok &= inside(12, -250, 190, 4, m, 7, 9, w, h) && Math.max(m[0] / m[1], m[1] / m[0]) <= 2.2f + 1e-3f;
        }
        check(ok, "for any cell the digit stays inside it and the squash never passes 2.2");

        section("2.23.1 clock fill: gap and row split");
        float[] cells = new float[4];
        NoteScene.splitRow(100, 870, 16, new float[]{0.5f, 0.5f}, 2, cells);
        check(Math.abs(cells[1] - cells[3]) < 1e-3f && Math.abs(cells[1] - 427f) < 1e-3f, "two equal digits get equal cells: " + cells[1]);
        check(Math.abs((cells[2] - (cells[0] + cells[1])) - 16f) < 1e-3f, "the gap between the cells is the fixed gap");
        check(Math.abs(cells[2] + cells[3] - (100 + 870)) < 1e-3f && cells[0] == 100, "the cells fill the line from edge to edge");
        NoteScene.splitRow(0, 800, 16, new float[]{0.25f, 0.55f}, 2, cells);
        check(cells[1] < cells[3] && Math.abs(cells[1] + cells[3] + 16 - 800) < 1e-3f, "a narrow digit gets a narrow cell and the line is still full");
        NoteScene.splitRow(0, 800, 16, new float[]{0.01f, 0.5f}, 2, cells);
        check(Math.abs(cells[1] / (800 - 16) - NoteScene.MIN_WEIGHT / (NoteScene.MIN_WEIGHT + 0.5f)) < 1e-3f, "a very narrow digit is held at the minimum weight");
        NoteScene.splitRow(10, 500, 16, new float[]{0.5f}, 1, cells);
        check(cells[0] == 10 && Math.abs(cells[1] - 500) < 1e-3f, "one digit takes the whole line");
        NoteScene.splitRow(0, 10, 16, new float[]{0.5f, 0.5f}, 2, cells);
        check(cells[1] == 0 && cells[3] == 0, "a line narrower than the gap gives empty cells, no negative width");
        float[] lines = new float[8];
        NoteScene.lines(new float[]{72, 72, 870, 936}, 1f, lines);
        check(lines[3] == lines[7] && lines[5] - (lines[1] + lines[3]) == 28f, "the two lines have the same height and a fixed gap");
        check(NoteScene.DIGIT_GAP == 16f, "the digit gap is 16 design px");

        section("2.23.1 clock fill: the left half at 1080p");
        float[] box = new float[4];
        NoteScene.clockBox(1920, 1080, 1f, box);
        check(box[0] == 72 && box[1] == 72 && box[2] == 870 && box[3] == 936, "the clock box inside the 960 by 1080 left half is 870 by 936");
        NoteScene.lines(new float[]{0, 0, box[2], box[3]}, 1f, lines);
        float inset = 14;
        float rowW = lines[2] - 2 * inset, rowH = lines[3] - 2 * inset;
        NoteScene.splitRow(lines[0] + inset, rowW, 16, new float[]{0.55f, 0.55f}, 2, cells);
        NoteScene.fitBounds(20, -280, 240, 0, cells[0], lines[1] + inset, cells[1], rowH, m);
        check(inside(20, -280, 240, 0, m, cells[0], lines[1] + inset, cells[1], rowH), "a real sized digit sits inside its cell");
        float w = 220 * m[0], h = 280 * m[1];
        check(h > 0.97f * rowH && w > 0.4f * cells[1], "and fills most of it (height " + h + " of " + rowH + ", width " + w + " of " + cells[1] + ")");

        section("2.23.1 clock font table");
        check(ClockFont.NAMES.length == 4 && ClockFont.FILES.length == 4, "four fonts");
        check(ClockFont.clamp(-1) == 0 && ClockFont.clamp(4) == 0 && ClockFont.clamp(3) == 3, "a bad id falls back to the default");
        check(ClockFont.next(3, 1) == 0 && ClockFont.next(0, -1) == 3 && ClockFont.next(1, 1) == 2, "next and previous wrap round");
        boolean names = true;
        for (int i = 0; i < 4; i++) names &= ClockFont.FILES[i].startsWith("fonts/clock-") && ClockFont.FILES[i].endsWith(".ttf") && !ClockFont.NAMES[i].contains("\u2014");
        check(names, "files are in assets/fonts and named clock-*.ttf");
        java.io.File dir = new java.io.File(System.getProperty("deck.src", "") + "/../../../../assets");
        if (dir.isDirectory()) {
            boolean present = true;
            for (String f : ClockFont.FILES) present &= new java.io.File(dir, f).isFile();
            check(present, "every font file in the table exists in assets");
            java.io.File lic = new java.io.File(dir, "../../docs/licenses");
            boolean l = new java.io.File(lic, "OFL-BarlowCondensed.txt").isFile() && new java.io.File(lic, "OFL-Oswald.txt").isFile()
                    && new java.io.File(lic, "OFL-BigShouldersDisplay.txt").isFile() && new java.io.File(lic, "OFL-SairaExtraCondensed.txt").isFile();
            check(l, "every font has its OFL licence text in docs/licenses");
        }
    }
}
