package com.lab06clone.clearscan.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
import com.lab06clone.clearscan.R;
import com.lab06clone.clearscan.camera.CameraHelper;
import com.lab06clone.clearscan.model.ShadowRemovalResult;
import com.lab06clone.clearscan.opencv.OpenCvHelper;
import com.lab06clone.clearscan.opencv.ShadowRemovalProcessor;
import com.lab06clone.clearscan.utils.ImageUtils;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "ClearScanActivity";
    private static final String KEY_SELECTED_IMAGE_URI = "selected_image_uri";
    private static final String KEY_PENDING_CAMERA_URI = "pending_camera_uri";
    private static final int MAX_LOADED_IMAGE_DIMENSION = 1280;
    private static final int MAX_DECODE_ATTEMPTS = 4;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executorService = Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<String> pickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::handleImagePicked);
    private final ActivityResultLauncher<Intent> cameraCaptureLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> handleCameraCaptureResult(result.getResultCode() == RESULT_OK)
            );

    private ImageView originalImageView;
    private ImageView processedImageView;
    private TextView originalPlaceholderTextView;
    private TextView processedPlaceholderTextView;
    private TextView statusTextView;
    private ProgressBar progressBar;
    private MaterialButton chooseImageButton;
    private MaterialButton takePhotoButton;
    private MaterialButton removeShadowButton;
    private MaterialButton resetButton;

    private @Nullable Uri selectedImageUri;
    private @Nullable Uri pendingCameraImageUri;
    private @Nullable Bitmap originalBitmap;
    private @Nullable Bitmap processedBitmap;
    private @Nullable Future<?> currentTask;
    private int activeTaskId;
    private boolean isBusy;
    private boolean isOpenCvReady;
    private CameraHelper cameraHelper;
    private ShadowRemovalProcessor shadowRemovalProcessor;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        cameraHelper = new CameraHelper(this);
        shadowRemovalProcessor = new ShadowRemovalProcessor();
        isOpenCvReady = OpenCvHelper.initialize();
        setupActions();

        if (savedInstanceState != null) {
            restoreState(savedInstanceState);
        } else {
            updateInitialStatus();
        }

        updateActionState();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (selectedImageUri != null) {
            outState.putString(KEY_SELECTED_IMAGE_URI, selectedImageUri.toString());
        }
        if (pendingCameraImageUri != null) {
            outState.putString(KEY_PENDING_CAMERA_URI, pendingCameraImageUri.toString());
        }
    }

    @Override
    protected void onDestroy() {
        cancelCurrentTask();
        executorService.shutdownNow();
        mainHandler.removeCallbacksAndMessages(null);
        originalImageView.setImageDrawable(null);
        processedImageView.setImageDrawable(null);
        ImageUtils.releaseBitmap(processedBitmap);
        processedBitmap = null;
        ImageUtils.releaseBitmap(originalBitmap);
        originalBitmap = null;
        super.onDestroy();
    }

    private void bindViews() {
        originalImageView = findViewById(R.id.imageOriginal);
        processedImageView = findViewById(R.id.imageProcessed);
        originalPlaceholderTextView = findViewById(R.id.textOriginalPlaceholder);
        processedPlaceholderTextView = findViewById(R.id.textProcessedPlaceholder);
        statusTextView = findViewById(R.id.textStatus);
        progressBar = findViewById(R.id.progressProcessing);
        chooseImageButton = findViewById(R.id.buttonChooseImage);
        takePhotoButton = findViewById(R.id.buttonTakePhoto);
        removeShadowButton = findViewById(R.id.buttonRemoveShadow);
        resetButton = findViewById(R.id.buttonReset);
    }

    private void setupActions() {
        chooseImageButton.setOnClickListener(view -> openImagePickerSafely());
        takePhotoButton.setOnClickListener(view -> launchCameraCapture());
        removeShadowButton.setOnClickListener(view -> startShadowRemoval());
        resetButton.setOnClickListener(view -> resetProcessedImage());
    }

    private void openImagePickerSafely() {
        if (isBusy) {
            return;
        }

        try {
            pickImageLauncher.launch("image/*");
        } catch (ActivityNotFoundException exception) {
            Log.e(TAG, "No image picker app found.", exception);
            updateStatus(R.string.status_image_picker_unavailable);
        } catch (IllegalStateException exception) {
            Log.e(TAG, "Image picker launcher is not ready.", exception);
            updateStatus(R.string.status_image_picker_failed);
        } catch (Exception exception) {
            Log.e(TAG, "Unable to launch image picker.", exception);
            updateStatus(R.string.status_image_picker_failed);
        }
    }

    private void handleImagePicked(@Nullable Uri imageUri) {
        if (imageUri == null) {
            if (originalBitmap == null) {
                updateInitialStatus();
            }
            return;
        }

        submitImageLoad(imageUri);
    }

    private void launchCameraCapture() {
        Uri captureUri;
        try {
            captureUri = cameraHelper.createCameraImageUri();
        } catch (IOException | SecurityException exception) {
            Log.e(TAG, "Failed to prepare camera capture file.", exception);
            updateStatus(R.string.status_camera_capture_failed);
            return;
        }

        Intent cameraIntent = cameraHelper.buildCameraCaptureIntent(
                captureUri,
                getString(R.string.camera_capture_label)
        );
        if (!cameraHelper.canHandleCameraIntent(cameraIntent)) {
            updateStatus(R.string.status_camera_unavailable);
            return;
        }

        pendingCameraImageUri = captureUri;
        updateStatus(R.string.status_open_camera);
        try {
            cameraHelper.grantCameraUriPermissions(cameraIntent, captureUri);
            cameraCaptureLauncher.launch(cameraIntent);
        } catch (ActivityNotFoundException exception) {
            Log.e(TAG, "No camera app found when launching capture.", exception);
            pendingCameraImageUri = null;
            cameraHelper.revokeCameraUriPermissions(captureUri);
            updateStatus(R.string.status_camera_unavailable);
        } catch (IllegalStateException | SecurityException exception) {
            Log.e(TAG, "Unable to launch camera capture.", exception);
            pendingCameraImageUri = null;
            cameraHelper.revokeCameraUriPermissions(captureUri);
            updateStatus(R.string.status_camera_capture_failed);
        }
    }

    private void handleCameraCaptureResult(boolean isSuccess) {
        Uri captureUri = pendingCameraImageUri;
        pendingCameraImageUri = null;

        if (captureUri != null) {
            cameraHelper.revokeCameraUriPermissions(captureUri);
        }

        if (!isSuccess || captureUri == null) {
            if (originalBitmap == null) {
                updateInitialStatus();
            } else {
                updateStatus(R.string.status_camera_capture_canceled);
            }
            return;
        }

        submitImageLoad(captureUri);
    }

    private void submitImageLoad(Uri imageUri) {
        int taskId = beginAsyncTask();
        setUiBusy(true);
        updateStatus(R.string.status_loading_image);

        currentTask = executorService.submit(() -> {
            try {
                Bitmap bitmap = ImageUtils.loadBitmapFromUri(
                        getContentResolver(),
                        imageUri,
                        MAX_LOADED_IMAGE_DIMENSION,
                        MAX_DECODE_ATTEMPTS
                );
                mainHandler.post(() -> onImageLoaded(taskId, imageUri, bitmap));
            } catch (ImageUtils.InvalidImageException exception) {
                Log.e(TAG, "Invalid image selected.", exception);
                mainHandler.post(() -> onImageLoadFailed(taskId, R.string.status_invalid_image));
            } catch (OutOfMemoryError error) {
                Log.e(TAG, "Out of memory while loading image.", error);
                mainHandler.post(() -> onImageLoadFailed(taskId, R.string.status_image_too_large));
            } catch (Exception exception) {
                Log.e(TAG, "Failed to load selected image.", exception);
                mainHandler.post(() -> onImageLoadFailed(taskId, R.string.status_image_load_failed));
            }
        });
    }

    private void onImageLoaded(int taskId, Uri imageUri, Bitmap bitmap) {
        if (taskId != activeTaskId || !canUpdateUi()) {
            ImageUtils.releaseBitmap(bitmap);
            return;
        }

        currentTask = null;
        if (bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
            ImageUtils.releaseBitmap(bitmap);
            onImageLoadFailed(taskId, R.string.status_invalid_image);
            return;
        }

        ImageUtils.releaseBitmap(originalBitmap);
        selectedImageUri = imageUri;
        originalBitmap = bitmap;
        showBitmap(originalImageView, originalPlaceholderTextView, originalBitmap);
        clearProcessedPreview();
        setUiBusy(false);
        updateStatus(isOpenCvReady
                ? R.string.status_image_selected
                : R.string.status_image_loaded_opencv_unavailable);
    }

    private void onImageLoadFailed(int taskId, int statusResId) {
        if (taskId != activeTaskId || !canUpdateUi()) {
            return;
        }

        currentTask = null;
        setUiBusy(false);
        updateStatus(statusResId);
    }

    private void startShadowRemoval() {
        Bitmap sourceBitmap = originalBitmap;
        if (sourceBitmap == null || sourceBitmap.isRecycled()) {
            updateInitialStatus();
            return;
        }

        if (!isOpenCvReady) {
            updateStatus(R.string.status_open_cv_unavailable);
            return;
        }

        int taskId = beginAsyncTask();
        clearProcessedPreview();
        setUiBusy(true);
        updateStatus(R.string.status_processing);

        Bitmap taskSourceBitmap;
        try {
            taskSourceBitmap = ImageUtils.copyBitmapForBackgroundWork(sourceBitmap);
        } catch (IOException exception) {
            Log.e(TAG, "Unable to prepare image for background processing.", exception);
            setUiBusy(false);
            updateStatus(R.string.status_processing_failed);
            return;
        }

        currentTask = executorService.submit(() -> {
            try {
                ShadowRemovalResult result = shadowRemovalProcessor.removeShadows(taskSourceBitmap);
                ImageUtils.releaseBitmap(taskSourceBitmap);
                mainHandler.post(() -> onProcessingSucceeded(taskId, result));
            } catch (OutOfMemoryError error) {
                Log.e(TAG, "Out of memory while processing image.", error);
                ImageUtils.releaseBitmap(taskSourceBitmap);
                mainHandler.post(() -> onProcessingFailed(taskId));
            } catch (Exception exception) {
                Log.e(TAG, "Shadow removal failed.", exception);
                ImageUtils.releaseBitmap(taskSourceBitmap);
                mainHandler.post(() -> onProcessingFailed(taskId));
            }
        });
    }

    private void onProcessingSucceeded(int taskId, ShadowRemovalResult result) {
        Bitmap resultBitmap = result.getProcessedBitmap();
        if (taskId != activeTaskId || !canUpdateUi()) {
            ImageUtils.releaseBitmap(resultBitmap);
            return;
        }

        currentTask = null;
        ImageUtils.releaseBitmap(processedBitmap);
        processedBitmap = resultBitmap;
        showBitmap(processedImageView, processedPlaceholderTextView, processedBitmap);
        setUiBusy(false);
        updateStatus(R.string.status_processing_complete);
    }

    private void onProcessingFailed(int taskId) {
        if (taskId != activeTaskId || !canUpdateUi()) {
            return;
        }

        currentTask = null;
        clearProcessedPreview();
        setUiBusy(false);
        updateStatus(R.string.status_processing_failed);
    }

    private void resetProcessedImage() {
        if (isBusy) {
            return;
        }

        clearProcessedPreview();
        if (originalBitmap == null || originalBitmap.isRecycled()) {
            updateInitialStatus();
        } else if (isOpenCvReady) {
            updateStatus(R.string.status_processed_cleared);
        } else {
            updateStatus(R.string.status_image_loaded_opencv_unavailable);
        }
        updateActionState();
    }

    private void restoreState(Bundle savedInstanceState) {
        String pendingCameraUriString = savedInstanceState.getString(KEY_PENDING_CAMERA_URI);
        if (pendingCameraUriString != null) {
            pendingCameraImageUri = Uri.parse(pendingCameraUriString);
        }

        String selectedImageUriString = savedInstanceState.getString(KEY_SELECTED_IMAGE_URI);
        if (selectedImageUriString != null) {
            submitImageLoad(Uri.parse(selectedImageUriString));
        } else {
            updateInitialStatus();
        }
    }

    private int beginAsyncTask() {
        cancelCurrentTask();
        activeTaskId++;
        return activeTaskId;
    }

    private void showBitmap(ImageView imageView, TextView placeholderView, @Nullable Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            imageView.setImageDrawable(null);
            placeholderView.setVisibility(View.VISIBLE);
            return;
        }

        imageView.setImageBitmap(bitmap);
        placeholderView.setVisibility(View.GONE);
    }

    private void clearProcessedPreview() {
        ImageUtils.releaseBitmap(processedBitmap);
        processedBitmap = null;
        processedImageView.setImageDrawable(null);
        processedPlaceholderTextView.setVisibility(View.VISIBLE);
    }

    private void cancelCurrentTask() {
        if (currentTask != null) {
            currentTask.cancel(true);
            currentTask = null;
        }
    }

    private void setUiBusy(boolean busy) {
        isBusy = busy;
        showLoading(busy);
        updateActionState();
    }

    private void updateActionState() {
        boolean hasValidOriginal = originalBitmap != null && !originalBitmap.isRecycled();
        chooseImageButton.setEnabled(!isBusy);
        takePhotoButton.setEnabled(!isBusy);
        resetButton.setEnabled(!isBusy);
        removeShadowButton.setEnabled(!isBusy && hasValidOriginal && isOpenCvReady);
    }

    private void showLoading(boolean isLoading) {
        progressBar.setVisibility(isLoading ? View.VISIBLE : View.GONE);
    }

    private boolean canUpdateUi() {
        return !isFinishing() && !isDestroyed();
    }

    private void updateInitialStatus() {
        updateStatus(isOpenCvReady
                ? R.string.status_no_image_selected
                : R.string.status_open_cv_load_failed);
    }

    private void updateStatus(int statusResId) {
        statusTextView.setText(statusResId);
    }
}
