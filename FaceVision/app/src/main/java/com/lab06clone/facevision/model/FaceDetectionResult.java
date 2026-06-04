package com.lab06clone.facevision.model;

import android.graphics.Bitmap;

public final class FaceDetectionResult {
    private final Bitmap processedBitmap;
    private final int faceCount;

    public FaceDetectionResult(Bitmap processedBitmap, int faceCount) {
        this.processedBitmap = processedBitmap;
        this.faceCount = faceCount;
    }

    public Bitmap getProcessedBitmap() {
        return processedBitmap;
    }

    public int getFaceCount() {
        return faceCount;
    }
}
