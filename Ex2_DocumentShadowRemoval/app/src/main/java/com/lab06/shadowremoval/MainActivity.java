package com.lab06.shadowremoval;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.google.android.material.button.MaterialButton;

import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "ShadowRemovalActivity";
    private static final String FILE_PROVIDER_AUTHORITY = "com.lab06.shadowremoval.fileprovider";
    private static final String KEY_SELECTED_IMAGE_URI = "selected_image_uri";
    private static final String KEY_PENDING_CAMERA_URI = "pending_camera_uri";
    private static final int MAX_LOADED_IMAGE_DIMENSION = 1280;
    private static final int MAX_PROCESSING_DIMENSION = 1280;
    private static final int MAX_DECODE_ATTEMPTS = 4;
    private static final int DILATION_KERNEL_SIZE = 7;
    private static final int MEDIAN_BLUR_SIZE = 21;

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

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        isOpenCvReady = initializeOpenCvSafely();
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
        releaseBitmap(processedBitmap);
        processedBitmap = null;
        releaseBitmap(originalBitmap);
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

    private boolean initializeOpenCvSafely() {
        try {
            boolean openCvLoaded = OpenCVLoader.initLocal();
            if (!openCvLoaded) {
                Log.e(TAG, "OpenCV initialization returned false.");
            }
            return openCvLoaded;
        } catch (RuntimeException | UnsatisfiedLinkError error) {
            Log.e(TAG, "OpenCV initialization failed.", error);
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
            captureUri = createCameraImageUri();
        } catch (IOException | SecurityException exception) {
            Log.e(TAG, "Failed to prepare camera capture file.", exception);
            updateStatus(R.string.status_camera_capture_failed);
            return;
        }

        Intent cameraIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        if (cameraIntent.resolveActivity(getPackageManager()) == null) {
            updateStatus(R.string.status_camera_unavailable);
            return;
        }

        pendingCameraImageUri = captureUri;
        cameraIntent.putExtra(MediaStore.EXTRA_OUTPUT, captureUri);
        cameraIntent.setClipData(
                ClipData.newUri(
                        getContentResolver(),
                        getString(R.string.camera_capture_label),
                        captureUri
                )
        );
        cameraIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

        grantCameraUriPermissions(cameraIntent, captureUri);
        updateStatus(R.string.status_open_camera);
        try {
            cameraCaptureLauncher.launch(cameraIntent);
        } catch (ActivityNotFoundException exception) {
            Log.e(TAG, "No camera app found when launching capture.", exception);
            pendingCameraImageUri = null;
            revokeUriPermission(
                    captureUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            );
            updateStatus(R.string.status_camera_unavailable);
        } catch (IllegalStateException | SecurityException exception) {
            Log.e(TAG, "Unable to launch camera capture.", exception);
            pendingCameraImageUri = null;
            revokeUriPermission(
                    captureUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            );
            updateStatus(R.string.status_camera_capture_failed);
        }
    }

    private void handleCameraCaptureResult(boolean isSuccess) {
        Uri captureUri = pendingCameraImageUri;
        pendingCameraImageUri = null;

        if (captureUri != null) {
            revokeUriPermission(
                    captureUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            );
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
                Bitmap bitmap = loadBitmapFromUri(imageUri);
                mainHandler.post(() -> onImageLoaded(taskId, imageUri, bitmap));
            } catch (InvalidImageException exception) {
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
            releaseBitmap(bitmap);
            return;
        }

        currentTask = null;
        if (bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
            releaseBitmap(bitmap);
            onImageLoadFailed(taskId, R.string.status_invalid_image);
            return;
        }

        releaseBitmap(originalBitmap);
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
            taskSourceBitmap = copyBitmapForBackgroundWork(sourceBitmap);
        } catch (IOException exception) {
            Log.e(TAG, "Unable to prepare image for background processing.", exception);
            setUiBusy(false);
            updateStatus(R.string.status_processing_failed);
            return;
        }

        currentTask = executorService.submit(() -> {
            Bitmap processingBitmap = taskSourceBitmap;
            try {
                processingBitmap = prepareBitmapForProcessing(taskSourceBitmap);
                Bitmap resultBitmap = removeDocumentShadows(processingBitmap);
                if (processingBitmap != taskSourceBitmap) {
                    releaseBitmap(processingBitmap);
                }
                releaseBitmap(taskSourceBitmap);
                mainHandler.post(() -> onProcessingSucceeded(taskId, resultBitmap));
            } catch (OutOfMemoryError error) {
                Log.e(TAG, "Out of memory while processing image.", error);
                if (processingBitmap != null && processingBitmap != taskSourceBitmap) {
                    releaseBitmap(processingBitmap);
                }
                releaseBitmap(taskSourceBitmap);
                mainHandler.post(() -> onProcessingFailed(taskId));
            } catch (Exception exception) {
                Log.e(TAG, "Shadow removal failed.", exception);
                if (processingBitmap != null && processingBitmap != taskSourceBitmap) {
                    releaseBitmap(processingBitmap);
                }
                releaseBitmap(taskSourceBitmap);
                mainHandler.post(() -> onProcessingFailed(taskId));
            }
        });
    }

    private void onProcessingSucceeded(int taskId, Bitmap resultBitmap) {
        if (taskId != activeTaskId || !canUpdateUi()) {
            releaseBitmap(resultBitmap);
            return;
        }

        currentTask = null;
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

    private Uri createCameraImageUri() throws IOException {
        File cameraImageDirectory = getCameraImageDirectory();
        if (!cameraImageDirectory.exists() && !cameraImageDirectory.mkdirs()) {
            throw new IOException("Unable to create camera image directory.");
        }

        File imageFile = File.createTempFile(
                "document_capture_",
                ".jpg",
                cameraImageDirectory
        );

        // FileProvider keeps camera capture compatible across modern Android versions.
        return FileProvider.getUriForFile(
                this,
                FILE_PROVIDER_AUTHORITY,
                imageFile
        );
    }

    private File getCameraImageDirectory() {
        File externalPicturesDirectory = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (externalPicturesDirectory != null) {
            return new File(externalPicturesDirectory, "camera_captures");
        }
        return new File(getFilesDir(), "camera_captures");
    }

    private void grantCameraUriPermissions(Intent cameraIntent, Uri captureUri) {
        int uriPermissionFlags =
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        List<ResolveInfo> resolvedActivities = getPackageManager().queryIntentActivities(
                cameraIntent,
                PackageManager.MATCH_DEFAULT_ONLY
        );

        for (ResolveInfo resolvedActivity : resolvedActivities) {
            grantUriPermission(
                    resolvedActivity.activityInfo.packageName,
                    captureUri,
                    uriPermissionFlags
            );
        }
    }

    private Bitmap loadBitmapFromUri(@Nullable Uri imageUri) throws IOException {
        if (imageUri == null) {
            throw new InvalidImageException("Selected image Uri is null.");
        }

        BitmapFactory.Options boundsOptions = new BitmapFactory.Options();
        boundsOptions.inJustDecodeBounds = true;
        try (InputStream boundsStream = getContentResolver().openInputStream(imageUri)) {
            if (boundsStream == null) {
                throw new IOException("Unable to open image bounds stream.");
            }
            BitmapFactory.decodeStream(boundsStream, null, boundsOptions);
        }

        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            throw new InvalidImageException("Selected image has invalid bounds.");
        }

        int inSampleSize = calculateInSampleSize(
                boundsOptions,
                MAX_LOADED_IMAGE_DIMENSION,
                MAX_LOADED_IMAGE_DIMENSION
        );

        IOException lastDecodeException = null;
        for (int attempt = 0; attempt < MAX_DECODE_ATTEMPTS; attempt++) {
            Bitmap decodedBitmap = null;
            Bitmap argbBitmap = null;
            try {
                decodedBitmap = decodeBitmapWithSampleSize(imageUri, inSampleSize);
                argbBitmap = ensureArgb8888Bitmap(decodedBitmap);
                if (argbBitmap != decodedBitmap) {
                    releaseBitmap(decodedBitmap);
                    decodedBitmap = null;
                }

                Bitmap resizedBitmap = resizeBitmapIfNeeded(argbBitmap, MAX_LOADED_IMAGE_DIMENSION);
                if (resizedBitmap != argbBitmap) {
                    releaseBitmap(argbBitmap);
                }
                return resizedBitmap;
            } catch (IOException exception) {
                releaseBitmap(decodedBitmap);
                if (argbBitmap != decodedBitmap) {
                    releaseBitmap(argbBitmap);
                }
                throw exception;
            } catch (OutOfMemoryError error) {
                releaseBitmap(decodedBitmap);
                if (argbBitmap != decodedBitmap) {
                    releaseBitmap(argbBitmap);
                }
                lastDecodeException = new IOException("Image is too large to load safely.", error);
                inSampleSize *= 2;
            }
        }

        throw lastDecodeException != null
                ? lastDecodeException
                : new IOException("Unable to load the selected image safely.");
    }

    private Bitmap decodeBitmapWithSampleSize(Uri imageUri, int inSampleSize) throws IOException {
        BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
        decodeOptions.inPreferredConfig = Bitmap.Config.ARGB_8888;
        decodeOptions.inDither = false;
        decodeOptions.inSampleSize = Math.max(1, inSampleSize);

        try (InputStream decodeStream = getContentResolver().openInputStream(imageUri)) {
            if (decodeStream == null) {
                throw new IOException("Unable to open image decode stream.");
            }

            Bitmap decodedBitmap = BitmapFactory.decodeStream(decodeStream, null, decodeOptions);
            if (decodedBitmap == null) {
                throw new InvalidImageException("Unable to decode selected image.");
            }
            return decodedBitmap;
        }
    }

    private Bitmap ensureArgb8888Bitmap(Bitmap sourceBitmap) throws IOException {
        if (sourceBitmap.getConfig() == Bitmap.Config.ARGB_8888) {
            return sourceBitmap;
        }

        try {
            Bitmap convertedBitmap = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false);
            if (convertedBitmap == null) {
                throw new IOException("Unable to convert image to ARGB_8888.");
            }
            return convertedBitmap;
        } catch (OutOfMemoryError error) {
            throw new IOException("Not enough memory to convert image.", error);
        }
    }

    private Bitmap copyBitmapForBackgroundWork(Bitmap sourceBitmap) throws IOException {
        if (sourceBitmap.isRecycled()) {
            throw new InvalidImageException("Source bitmap is no longer valid.");
        }

        try {
            Bitmap copiedBitmap = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false);
            if (copiedBitmap == null) {
                throw new IOException("Unable to copy image for background processing.");
            }
            return copiedBitmap;
        } catch (OutOfMemoryError error) {
            throw new IOException("Not enough memory to copy the image safely.", error);
        }
    }

    private Bitmap resizeBitmapIfNeeded(Bitmap sourceBitmap, int maxDimension) throws IOException {
        if (sourceBitmap.getWidth() <= 0 || sourceBitmap.getHeight() <= 0) {
            throw new InvalidImageException("Bitmap has invalid dimensions.");
        }

        int largestDimension = Math.max(sourceBitmap.getWidth(), sourceBitmap.getHeight());
        if (largestDimension <= maxDimension) {
            return sourceBitmap;
        }

        float scale = (float) maxDimension / largestDimension;
        int targetWidth = Math.max(1, Math.round(sourceBitmap.getWidth() * scale));
        int targetHeight = Math.max(1, Math.round(sourceBitmap.getHeight() * scale));

        try {
            Bitmap resizedBitmap = Bitmap.createScaledBitmap(
                    sourceBitmap,
                    targetWidth,
                    targetHeight,
                    true
            );
            if (resizedBitmap == null) {
                throw new IOException("Unable to resize bitmap safely.");
            }
            return resizedBitmap;
        } catch (OutOfMemoryError error) {
            throw new IOException("Not enough memory to resize bitmap.", error);
        }
    }

    private Bitmap prepareBitmapForProcessing(Bitmap sourceBitmap) throws IOException {
        if (sourceBitmap.isRecycled()) {
            throw new InvalidImageException("Source bitmap is no longer valid.");
        }
        return resizeBitmapIfNeeded(sourceBitmap, MAX_PROCESSING_DIMENSION);
    }

    private int calculateInSampleSize(
            BitmapFactory.Options options,
            int requestedWidth,
            int requestedHeight
    ) {
        int imageHeight = options.outHeight;
        int imageWidth = options.outWidth;
        int inSampleSize = 1;

        if (imageHeight <= 0 || imageWidth <= 0) {
            return inSampleSize;
        }

        while ((imageHeight / inSampleSize) > requestedHeight
                || (imageWidth / inSampleSize) > requestedWidth) {
            inSampleSize *= 2;
        }
        return Math.max(1, inSampleSize);
    }

    private Bitmap removeDocumentShadows(Bitmap sourceBitmap) {
        if (sourceBitmap.getWidth() <= 0 || sourceBitmap.getHeight() <= 0) {
            throw new IllegalArgumentException("Bitmap dimensions must be valid for processing.");
        }

        Mat rgbaMat = new Mat();
        Mat bgrMat = new Mat();
        Mat labMat = new Mat();
        Mat mergedLabMat = new Mat();
        Mat outputBgrMat = new Mat();
        Mat outputRgbaMat = new Mat();
        Mat kernel = Imgproc.getStructuringElement(
                Imgproc.MORPH_RECT,
                new Size(DILATION_KERNEL_SIZE, DILATION_KERNEL_SIZE)
        );
        List<Mat> labChannels = new ArrayList<>();
        List<Mat> processedChannels = new ArrayList<>();

        try {
            // Step 1: Convert the selected Bitmap into an OpenCV Mat for image processing.
            Utils.bitmapToMat(sourceBitmap, rgbaMat);

            // Step 2: Convert the Android RGBA image into Lab so brightness and color are separated.
            Imgproc.cvtColor(rgbaMat, bgrMat, Imgproc.COLOR_RGBA2BGR);
            Imgproc.cvtColor(bgrMat, labMat, Imgproc.COLOR_BGR2Lab);

            // Step 3: Split the Lab image into separate channels and correct each one independently.
            Core.split(labMat, labChannels);
            for (Mat channel : labChannels) {
                processedChannels.add(removeShadowsFromChannel(channel, kernel));
            }

            // Step 5: Merge the cleaned channels back into a single Lab image.
            Core.merge(processedChannels, mergedLabMat);

            // Step 6: Convert the processed Lab result back into an RGB Bitmap for display.
            Imgproc.cvtColor(mergedLabMat, outputBgrMat, Imgproc.COLOR_Lab2BGR);
            Imgproc.cvtColor(outputBgrMat, outputRgbaMat, Imgproc.COLOR_BGR2RGBA);

            Bitmap resultBitmap = Bitmap.createBitmap(
                    outputRgbaMat.cols(),
                    outputRgbaMat.rows(),
                    Bitmap.Config.ARGB_8888
            );
            Utils.matToBitmap(outputRgbaMat, resultBitmap);
            return resultBitmap;
        } finally {
            for (Mat channel : labChannels) {
                channel.release();
            }
            for (Mat channel : processedChannels) {
                channel.release();
            }
            kernel.release();
            rgbaMat.release();
            bgrMat.release();
            labMat.release();
            mergedLabMat.release();
            outputBgrMat.release();
            outputRgbaMat.release();
        }
    }

    private Mat removeShadowsFromChannel(Mat channel, Mat kernel) {
        Mat dilatedChannel = new Mat();
        Mat backgroundEstimate = new Mat();
        Mat channelDifference = new Mat();
        Mat invertedDifference = new Mat();
        Mat normalizedChannel = new Mat();

        try {
            // Step 4a: Dilate the channel so bright paper regions dominate over thin text details.
            Imgproc.dilate(channel, dilatedChannel, kernel);

            // Step 4b: Blur the dilated result to estimate the slow-changing document background.
            Imgproc.medianBlur(dilatedChannel, backgroundEstimate, MEDIAN_BLUR_SIZE);

            // Step 4c: Measure how far the original channel is from the estimated background.
            Core.absdiff(backgroundEstimate, channel, channelDifference);

            // Step 4d: Invert and normalize the difference so shadowed regions are brightened evenly.
            Core.bitwise_not(channelDifference, invertedDifference);
            Core.normalize(
                    invertedDifference,
                    normalizedChannel,
                    0,
                    255,
                    Core.NORM_MINMAX,
                    CvType.CV_8UC1
            );
            return normalizedChannel;
        } finally {
            dilatedChannel.release();
            backgroundEstimate.release();
            channelDifference.release();
            invertedDifference.release();
        }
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
        releaseBitmap(processedBitmap);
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

    private void releaseBitmap(@Nullable Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }

    private static final class InvalidImageException extends IOException {
        InvalidImageException(String message) {
            super(message);
        }
    }
}
