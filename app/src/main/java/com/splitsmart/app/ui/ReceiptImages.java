package com.splitsmart.app.ui;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.splitsmart.app.R;
import com.splitsmart.app.business.ReceiptManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Shrinks picked photos to fit in Firestore and decodes stored ones. Run off the main thread. */
final class ReceiptImages {
    private static final int MAX_SIDE = 1600;
    static final int THUMBNAIL_PX = 400;
    static final int FULL_PX = MAX_SIDE;

    private ReceiptImages() {
    }

    /** Reads a picked image upright and returns a JPEG no larger than the receipt limit. */
    static byte[] compress(ContentResolver resolver, Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = open(resolver, uri)) {
            BitmapFactory.decodeStream(in, null, options);
        }
        if (options.outWidth <= 0) throw new IOException("That file isn't a readable image");
        options.inSampleSize = sampleSize(options, MAX_SIDE);
        options.inJustDecodeBounds = false;
        Bitmap bitmap;
        try (InputStream in = open(resolver, uri)) {
            bitmap = BitmapFactory.decodeStream(in, null, options);
        }
        if (bitmap == null) throw new IOException("That file isn't a readable image");
        bitmap = upright(bitmap, orientation(resolver, uri));

        for (int side = MAX_SIDE; side >= 200; side = side * 3 / 4) {
            Bitmap flat = flatten(bitmap, side);
            for (int quality = 85; quality >= 55; quality -= 15) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                flat.compress(Bitmap.CompressFormat.JPEG, quality, out);
                if (out.size() <= ReceiptManager.MAX_IMAGE_BYTES) return out.toByteArray();
            }
        }
        throw new IOException("Receipt image is too large");
    }

    static Bitmap decode(byte[] image, int maxSide) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(image, 0, image.length, options);
        options.inSampleSize = sampleSize(options, maxSide);
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(image, 0, image.length, options);
    }

    /** A square preview sized for a horizontal row. */
    static ImageView thumbnail(Context context, Bitmap bitmap, String description) {
        ImageView view = new ImageView(context);
        int size = UiUtils.dp(context, 96);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
        params.setMarginEnd(UiUtils.dp(context, 10));
        view.setLayoutParams(params);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setBackgroundResource(R.drawable.background_card);
        view.setImageBitmap(bitmap);
        view.setContentDescription(description);
        return view;
    }

    private static InputStream open(ContentResolver resolver, Uri uri) throws IOException {
        InputStream in = resolver.openInputStream(uri);
        if (in == null) throw new IOException("Could not open the image");
        return in;
    }

    private static int sampleSize(BitmapFactory.Options options, int maxSide) {
        int sample = 1;
        // Halve until the next halving would go below the size we want.
        while (Math.max(options.outWidth, options.outHeight) / (sample * 2) >= maxSide) sample *= 2;
        return sample;
    }

    private static int orientation(ContentResolver resolver, Uri uri) {
        try (InputStream in = open(resolver, uri)) {
            return new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException e) {
            return ExifInterface.ORIENTATION_NORMAL; // Format without rotation data.
        }
    }

    private static Bitmap upright(Bitmap bitmap, int orientation) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(-90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(270);
                break;
            default:
                return bitmap;
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
    }

    /** Scales to fit {@code maxSide} on white, since JPEG would turn transparent areas black. */
    private static Bitmap flatten(Bitmap source, int maxSide) {
        float scale = Math.min(1f, (float) maxSide / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, Math.round(source.getWidth() * scale));
        int height = Math.max(1, Math.round(source.getHeight() * scale));
        Bitmap result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(Bitmap.createScaledBitmap(source, width, height, true), 0, 0, null);
        return result;
    }
}
