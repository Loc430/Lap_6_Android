package com.lab06clone.clearscan.opencv;

import android.graphics.Bitmap;

import com.lab06clone.clearscan.model.ShadowRemovalResult;
import com.lab06clone.clearscan.utils.ImageUtils;

import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class ShadowRemovalProcessor {
    private static final int MAX_PROCESSING_DIMENSION = 1280;
    private static final int DILATION_KERNEL_SIZE = 7;
    private static final int MEDIAN_BLUR_SIZE = 21;

    public ShadowRemovalResult removeShadows(Bitmap sourceBitmap) throws IOException {
        if (sourceBitmap.isRecycled()) {
            throw new IOException("Source bitmap is no longer valid.");
        }

        Bitmap processingBitmap = ImageUtils.resizeBitmapIfNeeded(
                sourceBitmap,
                MAX_PROCESSING_DIMENSION
        );
        try {
            Bitmap processedBitmap = removeDocumentShadows(processingBitmap);
            return new ShadowRemovalResult(
                    processedBitmap,
                    processedBitmap.getWidth(),
                    processedBitmap.getHeight()
            );
        } finally {
            if (processingBitmap != sourceBitmap) {
                ImageUtils.releaseBitmap(processingBitmap);
            }
        }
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
            // Pipeline: Bitmap -> Lab channels -> background estimation -> normalized clean image.
            Utils.bitmapToMat(sourceBitmap, rgbaMat);
            Imgproc.cvtColor(rgbaMat, bgrMat, Imgproc.COLOR_RGBA2BGR);
            Imgproc.cvtColor(bgrMat, labMat, Imgproc.COLOR_BGR2Lab);

            Core.split(labMat, labChannels);
            for (Mat channel : labChannels) {
                processedChannels.add(removeShadowsFromChannel(channel, kernel));
            }

            Core.merge(processedChannels, mergedLabMat);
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
            Imgproc.dilate(channel, dilatedChannel, kernel);
            Imgproc.medianBlur(dilatedChannel, backgroundEstimate, MEDIAN_BLUR_SIZE);
            Core.absdiff(backgroundEstimate, channel, channelDifference);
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
}
