package com.lab06clone.clearscan.model;

import android.graphics.Bitmap;

public final class ShadowRemovalResult {
    private final Bitmap processedBitmap;
    private final int width;
    private final int height;

    public ShadowRemovalResult(Bitmap processedBitmap, int width, int height) {
        this.processedBitmap = processedBitmap;
        this.width = width;
        this.height = height;
    }

    public Bitmap getProcessedBitmap() {
        return processedBitmap;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }
}
