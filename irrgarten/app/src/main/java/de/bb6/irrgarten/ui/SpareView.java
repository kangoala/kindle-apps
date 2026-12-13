package de.bb6.irrgarten.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

/** Die übrige Platte neben dem Brett. Antippen dreht sie. */
public class SpareView extends View {
    private final TileArt art = new TileArt();
    private int open, treasure = -1;

    public SpareView(Context c) {
        super(c);
    }

    public void set(int open, int treasure) {
        this.open = open;
        this.treasure = treasure;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(), getHeight());
        art.draw(c, (getWidth() - s) / 2f, (getHeight() - s) / 2f, s, open, treasure, false, 0);
    }
}
