package com.lab06.facedetection;

import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import org.opencv.android.OpenCVLoader;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "FaceDetectionActivity";
    private static final String CASCADE_FILE_NAME = "haarcascade_frontalface_default.xml";
    private static final int MAX_IMAGE_DIMENSION = 1280;

    private ImageView selectedImageView;
    private TextView imagePlaceholderTextView;
    private TextView resultTextView;
    private ProgressBar loadingIndicator;
    private MaterialButton chooseImageButton;
    private MaterialButton detectFaceButton;
    private Bitmap selectedBitmap;
    private Bitmap displayedBitmap;
    private boolean isOpenCvReady;
    private boolean isBusy;
    private CascadeClassifier faceCascadeClassifier;
    private final ExecutorService executorService = Executors.newSingleThreadExecutor();

    private final ActivityResultLauncher<String> pickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::handleImagePicked);

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        isOpenCvReady = initializeOpenCvSafely();
        setClickListeners();
        updateSelectionState();
        showIdleStatus();
    }

    private void bindViews() {
        selectedImageView = findViewById(R.id.imageSelected);
        imagePlaceholderTextView = findViewById(R.id.textImagePlaceholder);
        resultTextView = findViewById(R.id.textResult);
        loadingIndicator = findViewById(R.id.progressLoading);
        chooseImageButton = findViewById(R.id.buttonChooseImage);
        detectFaceButton = findViewById(R.id.buttonDetectFace);
    }

    private void setClickListeners() {
        chooseImageButton.setOnClickListener(view -> openImagePickerSafely());
        detectFaceButton.setOnClickListener(view -> detectFacesInBackground());
    }

    private boolean initializeOpenCvSafely() {
        try {
            boolean openCvLoaded = OpenCVLoader.initLocal();
            if (!openCvLoaded) {
                Log.e(TAG, "OpenCV initialization returned false");
            }
            return openCvLoaded;
        } catch (RuntimeException | UnsatisfiedLinkError error) {
            Log.e(TAG, "OpenCV initialization failed", error);
            return false;
        }
    }

    private void openImagePickerSafely() {
        if (isBusy) {
            return;
        }

        try {
            pickImageLauncher.launch("image/*");
        } catch (ActivityNotFoundException exception) {
            Log.e(TAG, "No image picker app found", exception);
            showError(getString(R.string.result_picker_unavailable));
        } catch (IllegalStateException exception) {
            Log.e(TAG, "Image picker launcher is not ready", exception);
            showError(getString(R.string.result_picker_failed));
        } catch (Exception exception) {
            Log.e(TAG, "Unable to launch image picker", exception);
            showError(getString(R.string.result_picker_failed));
        }
    }

    private void handleImagePicked(@Nullable Uri imageUri) {
        if (imageUri == null) {
            if (selectedBitmap == null) {
                resultTextView.setText(R.string.result_selection_cancelled);
            }
            return;
        }

        setBusy(true);
        resultTextView.setText(R.string.result_loading_image);

        executorService.execute(() -> {
            try {
                Bitmap loadedBitmap = loadBitmapFromUri(imageUri);
                postToUiSafely(() -> applySelectedImage(loadedBitmap));
            } catch (SecurityException exception) {
                Log.e(TAG, "Permission denied while reading selected image", exception);
                postToUiSafely(() -> showError(getString(R.string.result_image_access_denied)));
            } catch (IOException exception) {
                Log.e(TAG, "Unable to load selected image", exception);
                postToUiSafely(() -> showError(getString(R.string.result_image_load_failed)));
            } catch (OutOfMemoryError error) {
                Log.e(TAG, "Selected image is too large to load safely", error);
                postToUiSafely(() -> showError(getString(R.string.result_image_too_large)));
            }
        });
    }

    private void updateSelectionState() {
        boolean hasSelectedImage = selectedBitmap != null && !selectedBitmap.isRecycled();
        imagePlaceholderTextView.setVisibility(hasSelectedImage ? View.GONE : View.VISIBLE);
        if (!hasSelectedImage && !isBusy) {
            clearDisplayedImage();
        }

        chooseImageButton.setEnabled(!isBusy);
        detectFaceButton.setEnabled(!isBusy && hasSelectedImage && isOpenCvReady);
    }

    private void showIdleStatus() {
        if (selectedBitmap == null) {
            if (isOpenCvReady) {
                resultTextView.setText(R.string.result_idle);
            } else {
                resultTextView.setText(R.string.result_opencv_unavailable);
            }
        } else if (!isOpenCvReady) {
            resultTextView.setText(R.string.result_opencv_unavailable);
        }
    }

    private void applySelectedImage(Bitmap loadedBitmap) {
        if (loadedBitmap == null || loadedBitmap.isRecycled()) {
            showError(getString(R.string.result_image_load_failed));
            return;
        }

        releaseDisplayedBitmapIfStandalone();
        releaseBitmap(selectedBitmap);
        selectedBitmap = loadedBitmap;
        displayedBitmap = loadedBitmap;
        selectedImageView.setImageBitmap(loadedBitmap);
        setBusy(false);

        if (isOpenCvReady) {
            resultTextView.setText(R.string.result_ready);
        } else {
            resultTextView.setText(R.string.result_opencv_unavailable);
        }
    }

    private void setBusy(boolean busy) {
        isBusy = busy;
        loadingIndicator.setVisibility(busy ? View.VISIBLE : View.GONE);
        updateSelectionState();

        if (!busy) {
            imagePlaceholderTextView.setVisibility(selectedBitmap == null ? View.VISIBLE : View.GONE);
        }
    }

    private void detectFacesInBackground() {
        if (selectedBitmap == null) {
            resultTextView.setText(R.string.result_idle);
            return;
        }

        if (!isOpenCvReady) {
            resultTextView.setText(R.string.result_opencv_unavailable);
            return;
        }

        setBusy(true);
        resultTextView.setText(R.string.result_detection_pending);

        executorService.execute(() -> {
            try {
                FaceDetectionResult detectionResult = detectFaces(selectedBitmap);
                postToUiSafely(() -> showDetectionResult(detectionResult));
            } catch (IllegalStateException exception) {
                Log.e(TAG, "Cascade classifier is unavailable", exception);
                postToUiSafely(() -> showError(exception.getMessage()));
            } catch (SecurityException exception) {
                Log.e(TAG, "Permission denied while processing selected image", exception);
                postToUiSafely(() -> showError(getString(R.string.result_image_access_denied)));
            } catch (IOException exception) {
                Log.e(TAG, "Unable to process selected image", exception);
                postToUiSafely(() -> showError(getString(R.string.result_image_load_failed)));
            } catch (OutOfMemoryError error) {
                Log.e(TAG, "Selected image is too large to process safely", error);
                postToUiSafely(() -> showError(getString(R.string.result_image_too_large)));
            } catch (Exception exception) {
                Log.e(TAG, "Unexpected face detection failure", exception);
                postToUiSafely(() -> showError(getString(R.string.result_detection_failed)));
            }
        });
    }

    private FaceDetectionResult detectFaces(Bitmap sourceBitmap) throws IOException {
        CascadeClassifier cascadeClassifier = loadCascadeClassifier();
        if (cascadeClassifier == null || cascadeClassifier.empty()) {
            throw new IllegalStateException(getString(R.string.result_cascade_missing));
        }

        Bitmap workingBitmap = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true);
        if (workingBitmap == null) {
            throw new IOException("Unable to prepare bitmap for face detection");
        }

        Mat rgbaMat = new Mat();
        Mat grayMat = new Mat();
        MatOfRect detectedFaces = new MatOfRect();

        try {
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
        }
    }

    private Bitmap loadBitmapFromUri(Uri imageUri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        BitmapFactory.Options boundsOptions = new BitmapFactory.Options();
        boundsOptions.inJustDecodeBounds = true;

        try (InputStream boundsStream = getContentResolver().openInputStream(imageUri)) {
            if (boundsStream == null) {
                throw new IOException("Image input stream is null");
            }

            BitmapFactory.decodeStream(boundsStream, null, boundsOptions);
        }

        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            throw new IOException("Unable to decode image bounds");
        }

        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inSampleSize = calculateInSampleSize(boundsOptions, MAX_IMAGE_DIMENSION, MAX_IMAGE_DIMENSION);

        try (InputStream inputStream = getContentResolver().openInputStream(imageUri)) {
            if (inputStream == null) {
                throw new IOException("Image input stream is null");
            }

            Bitmap decodedBitmap = BitmapFactory.decodeStream(inputStream, null, options);
            if (decodedBitmap == null) {
                throw new IOException("Unable to decode selected image");
            }

            Bitmap argbBitmap = decodedBitmap;
            if (decodedBitmap.getConfig() != Bitmap.Config.ARGB_8888) {
                argbBitmap = decodedBitmap.copy(Bitmap.Config.ARGB_8888, false);
                if (argbBitmap == null) {
                    releaseBitmap(decodedBitmap);
                    throw new IOException("Unable to copy image to ARGB_8888");
                }
                releaseBitmap(decodedBitmap);
            }

            Bitmap resizedBitmap = resizeBitmapIfNeeded(argbBitmap, MAX_IMAGE_DIMENSION);
            if (resizedBitmap != argbBitmap) {
                releaseBitmap(argbBitmap);
            }

            Bitmap mutableBitmap = resizedBitmap.copy(Bitmap.Config.ARGB_8888, true);
            if (mutableBitmap == null) {
                releaseBitmap(resizedBitmap);
                throw new IOException("Unable to prepare mutable bitmap");
            }

            if (mutableBitmap != resizedBitmap) {
                releaseBitmap(resizedBitmap);
            }
            return mutableBitmap;
        }
    }

    private int calculateInSampleSize(
            BitmapFactory.Options options,
            int requestedWidth,
            int requestedHeight
    ) {
        int height = options.outHeight;
        int width = options.outWidth;
        int inSampleSize = 1;

        while ((height / inSampleSize) > requestedHeight || (width / inSampleSize) > requestedWidth) {
            inSampleSize *= 2;
        }

        return Math.max(1, inSampleSize);
    }

    private Bitmap resizeBitmapIfNeeded(Bitmap sourceBitmap, int maxDimension) throws IOException {
        int bitmapWidth = sourceBitmap.getWidth();
        int bitmapHeight = sourceBitmap.getHeight();
        if (bitmapWidth <= 0 || bitmapHeight <= 0) {
            throw new IOException("Selected image has invalid dimensions");
        }

        int largestDimension = Math.max(bitmapWidth, bitmapHeight);
        if (largestDimension <= maxDimension) {
            return sourceBitmap;
        }

        float scale = (float) maxDimension / largestDimension;
        int targetWidth = Math.max(1, Math.round(bitmapWidth * scale));
        int targetHeight = Math.max(1, Math.round(bitmapHeight * scale));

        Bitmap resizedBitmap = Bitmap.createScaledBitmap(sourceBitmap, targetWidth, targetHeight, true);
        if (resizedBitmap == null) {
            throw new IOException("Unable to resize selected image");
        }
        return resizedBitmap;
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
        File cascadeDirectory = getDir("cascade", MODE_PRIVATE);
        File cascadeFile = new File(cascadeDirectory, CASCADE_FILE_NAME);
        if (cascadeFile.exists() && cascadeFile.length() > 0) {
            return cascadeFile;
        }

        // Keep the official OpenCV Haar cascade at:
        // app/src/main/assets/haarcascade_frontalface_default.xml
        // If that asset is removed, we fall back gracefully and tell the user what file is missing.
        try (InputStream inputStream = getAssets().open(CASCADE_FILE_NAME);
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

    private void showDetectionResult(FaceDetectionResult detectionResult) {
        setBusy(false);
        releaseDisplayedBitmapIfStandalone();
        displayedBitmap = detectionResult.processedBitmap;
        selectedImageView.setImageBitmap(detectionResult.processedBitmap);
        imagePlaceholderTextView.setVisibility(View.GONE);

        if (detectionResult.faceCount == 0) {
            resultTextView.setText(R.string.result_no_face_detected);
        } else {
            resultTextView.setText(
                    getResources().getQuantityString(
                            R.plurals.result_detected_faces,
                            detectionResult.faceCount,
                            detectionResult.faceCount
                    )
            );
        }
    }

    private void showError(@Nullable String message) {
        setBusy(false);
        resultTextView.setText(message != null ? message : getString(R.string.result_detection_failed));
    }

    private void postToUiSafely(Runnable action) {
        if (isFinishing() || isDestroyed()) {
            return;
        }

        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            action.run();
        });
    }

    @Override
    protected void onDestroy() {
        clearDisplayedImage();
        releaseDisplayedBitmapIfStandalone();
        releaseBitmap(selectedBitmap);
        displayedBitmap = null;
        selectedBitmap = null;
        super.onDestroy();
        executorService.shutdownNow();
    }

    private void releaseDisplayedBitmapIfStandalone() {
        if (displayedBitmap != null && displayedBitmap != selectedBitmap) {
            releaseBitmap(displayedBitmap);
        }
        displayedBitmap = null;
    }

    private void clearDisplayedImage() {
        selectedImageView.setImageDrawable(null);
        imagePlaceholderTextView.setVisibility(View.VISIBLE);
    }

    private void releaseBitmap(@Nullable Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }

    private static final class FaceDetectionResult {
        private final Bitmap processedBitmap;
        private final int faceCount;

        private FaceDetectionResult(Bitmap processedBitmap, int faceCount) {
            this.processedBitmap = processedBitmap;
            this.faceCount = faceCount;
        }
    }
}
