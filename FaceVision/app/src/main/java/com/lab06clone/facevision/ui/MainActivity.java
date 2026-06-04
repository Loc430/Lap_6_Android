package com.lab06clone.facevision.ui;

import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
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
import com.lab06clone.facevision.R;
import com.lab06clone.facevision.model.FaceDetectionResult;
import com.lab06clone.facevision.opencv.FaceDetectionProcessor;
import com.lab06clone.facevision.opencv.OpenCvHelper;
import com.lab06clone.facevision.utils.ImageUtils;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "FaceVisionActivity";
    private static final int MAX_IMAGE_DIMENSION = 1280;

    private final ExecutorService executorService = Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<String> pickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::handleImagePicked);

    private ImageView selectedImageView;
    private TextView imagePlaceholderTextView;
    private TextView resultTextView;
    private TextView faceCountTextView;
    private TextView openCvStatusTextView;
    private ProgressBar loadingIndicator;
    private MaterialButton chooseImageButton;
    private MaterialButton detectFaceButton;

    private @Nullable Bitmap selectedBitmap;
    private @Nullable Bitmap displayedBitmap;
    private boolean isOpenCvReady;
    private boolean isBusy;
    private FaceDetectionProcessor faceDetectionProcessor;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        isOpenCvReady = OpenCvHelper.initialize();
        faceDetectionProcessor = new FaceDetectionProcessor(this);
        setClickListeners();
        updateSelectionState();
        showIdleStatus();
    }

    private void bindViews() {
        selectedImageView = findViewById(R.id.imageSelected);
        imagePlaceholderTextView = findViewById(R.id.textImagePlaceholder);
        resultTextView = findViewById(R.id.textResult);
        faceCountTextView = findViewById(R.id.textFaceCount);
        openCvStatusTextView = findViewById(R.id.textOpenCvStatus);
        loadingIndicator = findViewById(R.id.progressLoading);
        chooseImageButton = findViewById(R.id.buttonChooseImage);
        detectFaceButton = findViewById(R.id.buttonDetectFace);
    }

    private void setClickListeners() {
        chooseImageButton.setOnClickListener(view -> openImagePickerSafely());
        detectFaceButton.setOnClickListener(view -> detectFacesInBackground());
    }

    private void openImagePickerSafely() {
        if (isBusy) {
            return;
        }

        try {
            pickImageLauncher.launch("image/*");
        } catch (ActivityNotFoundException exception) {
            Log.e(TAG, "No image picker app found.", exception);
            showError(getString(R.string.result_picker_unavailable));
        } catch (IllegalStateException exception) {
            Log.e(TAG, "Image picker launcher is not ready.", exception);
            showError(getString(R.string.result_picker_failed));
        } catch (Exception exception) {
            Log.e(TAG, "Unable to launch image picker.", exception);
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
                Bitmap loadedBitmap = ImageUtils.loadBitmapFromUri(
                        getContentResolver(),
                        imageUri,
                        MAX_IMAGE_DIMENSION
                );
                postToUiSafely(() -> applySelectedImage(loadedBitmap));
            } catch (SecurityException exception) {
                Log.e(TAG, "Permission denied while reading selected image.", exception);
                postToUiSafely(() -> showError(getString(R.string.result_image_access_denied)));
            } catch (IOException exception) {
                Log.e(TAG, "Unable to load selected image.", exception);
                postToUiSafely(() -> showError(getString(R.string.result_image_load_failed)));
            } catch (OutOfMemoryError error) {
                Log.e(TAG, "Selected image is too large to load safely.", error);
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
        openCvStatusTextView.setText(isOpenCvReady
                ? R.string.stat_opencv_ready
                : R.string.stat_opencv_unavailable);
    }

    private void showIdleStatus() {
        faceCountTextView.setText(R.string.stat_face_count_zero);
        if (selectedBitmap == null) {
            resultTextView.setText(isOpenCvReady
                    ? R.string.result_idle
                    : R.string.result_opencv_unavailable);
        } else if (!isOpenCvReady) {
            resultTextView.setText(R.string.result_opencv_unavailable);
        }
    }

    private void applySelectedImage(Bitmap loadedBitmap) {
        if (loadedBitmap.isRecycled()) {
            showError(getString(R.string.result_image_load_failed));
            return;
        }

        releaseDisplayedBitmapIfStandalone();
        ImageUtils.releaseBitmap(selectedBitmap);
        selectedBitmap = loadedBitmap;
        displayedBitmap = loadedBitmap;
        selectedImageView.setImageBitmap(loadedBitmap);
        faceCountTextView.setText(R.string.stat_face_count_zero);
        setBusy(false);

        resultTextView.setText(isOpenCvReady
                ? R.string.result_ready
                : R.string.result_opencv_unavailable);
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
        Bitmap sourceBitmap = selectedBitmap;
        if (sourceBitmap == null || sourceBitmap.isRecycled()) {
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
                FaceDetectionResult detectionResult = faceDetectionProcessor.detectFaces(sourceBitmap);
                postToUiSafely(() -> showDetectionResult(detectionResult));
            } catch (IllegalStateException exception) {
                Log.e(TAG, "Cascade classifier is unavailable.", exception);
                postToUiSafely(() -> showError(exception.getMessage()));
            } catch (SecurityException exception) {
                Log.e(TAG, "Permission denied while processing selected image.", exception);
                postToUiSafely(() -> showError(getString(R.string.result_image_access_denied)));
            } catch (IOException exception) {
                Log.e(TAG, "Unable to process selected image.", exception);
                postToUiSafely(() -> showError(getString(R.string.result_image_load_failed)));
            } catch (OutOfMemoryError error) {
                Log.e(TAG, "Selected image is too large to process safely.", error);
                postToUiSafely(() -> showError(getString(R.string.result_image_too_large)));
            } catch (Exception exception) {
                Log.e(TAG, "Unexpected face detection failure.", exception);
                postToUiSafely(() -> showError(getString(R.string.result_detection_failed)));
            }
        });
    }

    private void showDetectionResult(FaceDetectionResult detectionResult) {
        setBusy(false);
        releaseDisplayedBitmapIfStandalone();
        displayedBitmap = detectionResult.getProcessedBitmap();
        selectedImageView.setImageBitmap(detectionResult.getProcessedBitmap());
        imagePlaceholderTextView.setVisibility(View.GONE);

        int faceCount = detectionResult.getFaceCount();
        faceCountTextView.setText(String.valueOf(faceCount));
        if (faceCount == 0) {
            resultTextView.setText(R.string.result_no_face_detected);
        } else {
            resultTextView.setText(
                    getResources().getQuantityString(
                            R.plurals.result_detected_faces,
                            faceCount,
                            faceCount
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
        ImageUtils.releaseBitmap(selectedBitmap);
        displayedBitmap = null;
        selectedBitmap = null;
        super.onDestroy();
        executorService.shutdownNow();
    }

    private void releaseDisplayedBitmapIfStandalone() {
        if (displayedBitmap != null && displayedBitmap != selectedBitmap) {
            ImageUtils.releaseBitmap(displayedBitmap);
        }
        displayedBitmap = null;
    }

    private void clearDisplayedImage() {
        selectedImageView.setImageDrawable(null);
        imagePlaceholderTextView.setVisibility(View.VISIBLE);
    }
}
