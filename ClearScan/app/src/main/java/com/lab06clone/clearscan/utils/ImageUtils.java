package com.lab06clone.clearscan.utils;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.IOException;
import java.io.InputStream;

public final class ImageUtils {
    private ImageUtils() {
    }

    public static Bitmap loadBitmapFromUri(
            ContentResolver contentResolver,
            Uri imageUri,
            int maxDimension,
            int maxDecodeAttempts
    ) throws IOException {
        if (imageUri == null) {
            throw new InvalidImageException("Selected image Uri is null.");
        }

        BitmapFactory.Options boundsOptions = new BitmapFactory.Options();
        boundsOptions.inJustDecodeBounds = true;
        try (InputStream boundsStream = contentResolver.openInputStream(imageUri)) {
            if (boundsStream == null) {
                throw new IOException("Unable to open image bounds stream.");
            }
            BitmapFactory.decodeStream(boundsStream, null, boundsOptions);
        }

        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            throw new InvalidImageException("Selected image has invalid bounds.");
        }

        int inSampleSize = calculateInSampleSize(boundsOptions, maxDimension, maxDimension);
        IOException lastDecodeException = null;
        for (int attempt = 0; attempt < maxDecodeAttempts; attempt++) {
            Bitmap decodedBitmap = null;
            Bitmap argbBitmap = null;
            try {
                decodedBitmap = decodeBitmapWithSampleSize(
                        contentResolver,
                        imageUri,
                        inSampleSize
                );
                argbBitmap = ensureArgb8888Bitmap(decodedBitmap);
                if (argbBitmap != decodedBitmap) {
                    releaseBitmap(decodedBitmap);
                    decodedBitmap = null;
                }

                Bitmap resizedBitmap = resizeBitmapIfNeeded(argbBitmap, maxDimension);
                if (resizedBitmap != argbBitmap) {
                    releaseBitmap(argbBitmap);
                    argbBitmap = null;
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

    public static Bitmap copyBitmapForBackgroundWork(Bitmap sourceBitmap) throws IOException {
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

    public static Bitmap resizeBitmapIfNeeded(Bitmap sourceBitmap, int maxDimension) throws IOException {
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

    public static void releaseBitmap(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }

    private static Bitmap decodeBitmapWithSampleSize(
            ContentResolver contentResolver,
            Uri imageUri,
            int inSampleSize
    ) throws IOException {
        BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
        decodeOptions.inPreferredConfig = Bitmap.Config.ARGB_8888;
        decodeOptions.inSampleSize = Math.max(1, inSampleSize);

        try (InputStream decodeStream = contentResolver.openInputStream(imageUri)) {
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

    private static Bitmap ensureArgb8888Bitmap(Bitmap sourceBitmap) throws IOException {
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

    private static int calculateInSampleSize(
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

    public static final class InvalidImageException extends IOException {
        public InvalidImageException(String message) {
            super(message);
        }
    }
}
