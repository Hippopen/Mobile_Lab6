package com.example.lab6application;

import android.graphics.Bitmap;

import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;

public final class DocumentShadowRemover {

    private DocumentShadowRemover() {
    }

    public static Bitmap removeShadow(Bitmap input) {
        if (input == null) {
            throw new IllegalArgumentException("Input bitmap must not be null");
        }

        Bitmap source = input;
        if (input.getConfig() != Bitmap.Config.ARGB_8888) {
            source = input.copy(Bitmap.Config.ARGB_8888, false);
        }

        Mat rgba = new Mat();
        Mat rgb = new Mat();
        Mat hsv = new Mat();
        Mat dilatedValue = new Mat();
        Mat blurredBackground = new Mat();
        Mat shadowDifference = new Mat();
        Mat invertedDifference = new Mat();
        Mat normalizedValue = new Mat();
        Mat correctedHsv = new Mat();
        Mat resultRgb = new Mat();
        Mat resultRgba = new Mat();
        Mat kernel = new Mat();
        List<Mat> hsvChannels = new ArrayList<>(3);
        boolean normalizedValueInChannels = false;

        try {
            Utils.bitmapToMat(source, rgba);
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB);
            Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV);
            Core.split(hsv, hsvChannels);

            Mat originalValue = hsvChannels.get(2);

            // Estimate the local background illumination from the value channel.
            kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(7, 7));
            Imgproc.dilate(originalValue, dilatedValue, kernel);
            Imgproc.medianBlur(dilatedValue, blurredBackground, 21);

            // Shadows become bright after inversion; normalization expands contrast.
            Core.absdiff(originalValue, blurredBackground, shadowDifference);
            Core.bitwise_not(shadowDifference, invertedDifference);
            Core.normalize(invertedDifference, normalizedValue, 0, 255, Core.NORM_MINMAX);

            originalValue.release();
            hsvChannels.set(2, normalizedValue);
            normalizedValueInChannels = true;
            Core.merge(hsvChannels, correctedHsv);

            Imgproc.cvtColor(correctedHsv, resultRgb, Imgproc.COLOR_HSV2RGB);
            Imgproc.cvtColor(resultRgb, resultRgba, Imgproc.COLOR_RGB2RGBA);

            Bitmap output = Bitmap.createBitmap(resultRgba.cols(), resultRgba.rows(), Bitmap.Config.ARGB_8888);
            Utils.matToBitmap(resultRgba, output);
            return output;
        } finally {
            rgba.release();
            rgb.release();
            hsv.release();
            dilatedValue.release();
            blurredBackground.release();
            shadowDifference.release();
            invertedDifference.release();
            if (!normalizedValueInChannels) {
                normalizedValue.release();
            }
            correctedHsv.release();
            resultRgb.release();
            resultRgba.release();
            kernel.release();
            for (Mat channel : hsvChannels) {
                if (channel != null && !channel.empty()) {
                    channel.release();
                }
            }
            if (source != input) {
                source.recycle();
            }
        }
    }
}
