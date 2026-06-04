package com.lab06clone.facevision.opencv;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Log;

import androidx.annotation.Nullable;

import com.lab06clone.facevision.R;
import com.lab06clone.facevision.model.FaceDetectionResult;
import com.lab06clone.facevision.utils.ImageUtils;

import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.core.MatOfRect;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.opencv.objdetect.CascadeClassifier;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class FaceDetectionProcessor {
    private static final String TAG = "FaceDetectionProcessor";
    private static final String CASCADE_FILE_NAME = "haarcascade_frontalface_default.xml";

    private final Context appContext;
    private @Nullable CascadeClassifier faceCascadeClassifier;

    public FaceDetectionProcessor(Context context) {
        appContext = context.getApplicationContext();
    }

    public FaceDetectionResult detectFaces(Bitmap sourceBitmap) throws IOException {
        CascadeClassifier cascadeClassifier = loadCascadeClassifier();
        if (cascadeClassifier == null || cascadeClassifier.empty()) {
            throw new IllegalStateException(appContext.getString(R.string.result_cascade_missing));
        }

        Bitmap workingBitmap = ImageUtils.copyBitmapForProcessing(sourceBitmap);
        Mat rgbaMat = new Mat();
        Mat grayMat = new Mat();
        MatOfRect detectedFaces = new MatOfRect();

        try {
            // Pipeline: bitmap -> grayscale Mat -> histogram equalization -> Haar cascade boxes.
            Utils.bitmapToMat(workingBitmap, rgbaMat);
            Imgproc.cvtColor(rgbaMat, grayMat, Imgproc.COLOR_RGBA2GRAY);
            Imgproc.equalizeHist(grayMat, grayMat);

            cascadeClassifier.detectMultiScale(
                    grayMat,
                    detectedFaces,
                    1.1,
                    4,
                    0,
                    new Size(80, 80),
                    new Size()
            );

            Rect[] facesArray = detectedFaces.toArray();
            for (Rect face : facesArray) {
                Imgproc.rectangle(rgbaMat, face.tl(), face.br(), new Scalar(0, 255, 0, 255), 4);
            }

            Bitmap processedBitmap = Bitmap.createBitmap(
                    rgbaMat.cols(),
                    rgbaMat.rows(),
                    Bitmap.Config.ARGB_8888
            );
            Utils.matToBitmap(rgbaMat, processedBitmap);
            return new FaceDetectionResult(processedBitmap, facesArray.length);
        } finally {
            rgbaMat.release();
            grayMat.release();
            detectedFaces.release();
            ImageUtils.releaseBitmap(workingBitmap);
        }
    }

    @Nullable
    private CascadeClassifier loadCascadeClassifier() throws IOException {
        if (faceCascadeClassifier != null && !faceCascadeClassifier.empty()) {
            return faceCascadeClassifier;
        }

        File cascadeFile = copyCascadeFileToInternalStorage();
        if (cascadeFile == null) {
            Log.e(TAG, "Cascade file could not be copied from assets: " + CASCADE_FILE_NAME);
            return null;
        }

        CascadeClassifier cascadeClassifier = new CascadeClassifier(cascadeFile.getAbsolutePath());
        if (cascadeClassifier.empty()) {
            Log.e(TAG, "Cascade classifier failed to load from " + cascadeFile.getAbsolutePath());
            return null;
        }

        faceCascadeClassifier = cascadeClassifier;
        return faceCascadeClassifier;
    }

    @Nullable
    private File copyCascadeFileToInternalStorage() throws IOException {
        File cascadeDirectory = appContext.getDir("cascade", Context.MODE_PRIVATE);
        File cascadeFile = new File(cascadeDirectory, CASCADE_FILE_NAME);
        if (cascadeFile.exists() && cascadeFile.length() > 0) {
            return cascadeFile;
        }

        try (InputStream inputStream = appContext.getAssets().open(CASCADE_FILE_NAME);
             OutputStream outputStream = new FileOutputStream(cascadeFile)) {
            byte[] buffer = new byte[4096];
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
            }
            outputStream.flush();
        } catch (IOException exception) {
            Log.e(TAG, "Missing Haar cascade asset: " + CASCADE_FILE_NAME, exception);
            return null;
        }

        return cascadeFile;
    }
}
