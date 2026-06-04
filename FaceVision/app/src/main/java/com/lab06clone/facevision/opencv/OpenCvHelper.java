package com.lab06clone.facevision.opencv;

import android.util.Log;

import org.opencv.android.OpenCVLoader;

public final class OpenCvHelper {
    private static final String TAG = "FaceVisionOpenCV";

    private OpenCvHelper() {
    }

    public static boolean initialize() {
        try {
            boolean isLoaded = OpenCVLoader.initLocal();
            if (!isLoaded) {
                Log.e(TAG, "OpenCV initialization returned false.");
            }
            return isLoaded;
        } catch (RuntimeException | UnsatisfiedLinkError error) {
            Log.e(TAG, "OpenCV initialization failed.", error);
            return false;
        }
    }
}
