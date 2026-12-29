package com.threethan.launcher.activity;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

final class SafePhoto {
    // Reopen the encrypted stream for each pass. Never write plaintext to cache.
    static Bitmap decode(SafeVault vault, File file) throws Exception {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = vault.content(file)) {
            BitmapFactory.decodeStream(input,null,options);
        }
        int edge = Math.max(options.outWidth, options.outHeight);
        if (edge <= 0) throw new IOException("Invalid image");
        options.inSampleSize = 1;
        while (edge / options.inSampleSize > 2048) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        int orientation = 1;
        try (InputStream input = vault.content(file)) {
            orientation = new ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
        } catch (IOException ignored) { /* Some formats have no EXIF support. */ }
        Bitmap image;
        try (InputStream input = vault.content(file)) {
            image = BitmapFactory.decodeStream(input,null,options);
        }
        if (image == null) throw new IOException("Unsupported image");
        Matrix transform = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1,1);
            case ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1,-1);
            case ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180);
            case ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90);
            case ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(270);
            case ExifInterface.ORIENTATION_TRANSPOSE -> transform.setValues(new float[]{0,1,0,1,0,0,0,0,1});
            case ExifInterface.ORIENTATION_TRANSVERSE -> transform.setValues(new float[]{0,-1,0,-1,0,0,0,0,1});
            default -> { return image; }
        }
        Bitmap rotated = Bitmap.createBitmap(image,0,0,image.getWidth(),image.getHeight(),transform,true);
        if (rotated != image) image.recycle();
        return rotated;
    }
}
