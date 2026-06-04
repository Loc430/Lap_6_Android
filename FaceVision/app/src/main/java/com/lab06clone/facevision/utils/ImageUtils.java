package com.lab06clone.facevision.utils;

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
            int maxDimension
    ) throws IOException {
        BitmapFactory.Options boundsOptions = new BitmapFactory.Options();
        boundsOptions.inJustDecodeBounds = true;

        try (InputStream boundsStream = contentResolver.openInputStream(imageUri)) {
            if (boundsStream == null) {
                throw new IOException("Image input stream is null.");
            }
            BitmapFactory.decodeStream(boundsStream, null, boundsOptions);
        }

        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            throw new IOException("Unable to decode image bounds.");
        }

        BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
        decodeOptions.inPreferredConfig = Bitmap.Config.ARGB_8888;
        decodeOptions.inSampleSize = calculateInSampleSize(
                boundsOptions,
                maxDimension,
                maxDimension
        );

        try (InputStream inputStream = contentResolver.openInputStream(imageUri)) {
            if (inputStream == null) {
                throw new IOException("Image input stream is null.");
            }

            Bitmap decodedBitmap = BitmapFactory.decodeStream(inputStream, null, decodeOptions);
            if (decodedBitmap == null) {
                throw new IOException("Unable to decode selected image.");
            }

            Bitmap argbBitmap = ensureArgb8888Bitmap(decodedBitmap);
            if (argbBitmap != decodedBitmap) {
                releaseBitmap(decodedBitmap);
            }

            Bitmap resizedBitmap = resizeBitmapIfNeeded(argbBitmap, maxDimension);
            if (resizedBitmap != argbBitmap) {
                releaseBitmap(argbBitmap);
            }

            Bitmap mutableBitmap = resizedBitmap.copy(Bitmap.Config.ARGB_8888, true);
            if (mutableBitmap == null) {
                releaseBitmap(resizedBitmap);
                throw new IOException("Unable to prepare mutable bitmap.");
            }

            if (mutableBitmap != resizedBitmap) {
                releaseBitmap(resizedBitmap);
            }
            return mutableBitmap;
        }
    }

    public static Bitmap copyBitmapForProcessing(Bitmap sourceBitmap) throws IOException {
        if (sourceBitmap.isRecycled()) {
            throw new IOException("Source bitmap is no longer valid.");
        }

        try {
            Bitmap workingBitmap = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true);
            if (workingBitmap == null) {
                throw new IOException("Unable to prepare bitmap for processing.");
            }
            return workingBitmap;
        } catch (OutOfMemoryError error) {
            throw new IOException("Not enough memory to copy image for processing.", error);
        }
    }

    public static Bitmap resizeBitmapIfNeeded(Bitmap sourceBitmap, int maxDimension) throws IOException {
        int bitmapWidth = sourceBitmap.getWidth();
        int bitmapHeight = sourceBitmap.getHeight();
        if (bitmapWidth <= 0 || bitmapHeight <= 0) {
            throw new IOException("Selected image has invalid dimensions.");
        }

        int largestDimension = Math.max(bitmapWidth, bitmapHeight);
        if (largestDimension <= maxDimension) {
            return sourceBitmap;
        }

        float scale = (float) maxDimension / largestDimension;
        int targetWidth = Math.max(1, Math.round(bitmapWidth * scale));
        int targetHeight = Math.max(1, Math.round(bitmapHeight * scale));

        try {
            Bitmap resizedBitmap = Bitmap.createScaledBitmap(
                    sourceBitmap,
                    targetWidth,
                    targetHeight,
                    true
            );
            if (resizedBitmap == null) {
                throw new IOException("Unable to resize selected image.");
            }
            return resizedBitmap;
        } catch (OutOfMemoryError error) {
            throw new IOException("Not enough memory to resize image.", error);
        }
    }

    public static void releaseBitmap(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }

    private static Bitmap ensureArgb8888Bitmap(Bitmap sourceBitmap) throws IOException {
        if (sourceBitmap.getConfig() == Bitmap.Config.ARGB_8888) {
            return sourceBitmap;
        }

        Bitmap convertedBitmap = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false);
        if (convertedBitmap == null) {
            throw new IOException("Unable to copy image to ARGB_8888.");
        }
        return convertedBitmap;
    }

    private static int calculateInSampleSize(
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
}
