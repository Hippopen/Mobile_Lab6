package com.example.lab6application;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.opencv.android.OpenCVLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final int MAX_IMAGE_DIMENSION = 1800;

    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ImageView originalImageView;
    private ImageView resultImageView;
    private ProgressBar progressBar;
    private Button loadImageButton;
    private Button capturePhotoButton;
    private Button removeShadowButton;
    private Button resetButton;
    private Button saveResultButton;

    private Bitmap selectedBitmap;
    private Bitmap processedBitmap;
    private boolean openCvReady;

    private final ActivityResultLauncher<String> imagePickerLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null) {
                    showToast(R.string.select_image_cancelled);
                    return;
                }
                loadSelectedImage(uri);
            });

    private final ActivityResultLauncher<Void> cameraPreviewLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicturePreview(), bitmap -> {
                if (bitmap == null) {
                    showToast(R.string.capture_failed);
                    return;
                }
                setSelectedBitmap(ensureArgb8888(bitmap));
                showToast(R.string.image_loaded);
            });

    private final ActivityResultLauncher<String> writeStoragePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) {
                    saveProcessedBitmap();
                } else {
                    showToast(R.string.storage_permission_denied);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        bindViews();
        initializeOpenCv();
        configureActions();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        imageExecutor.shutdownNow();
    }

    private void bindViews() {
        originalImageView = findViewById(R.id.originalImageView);
        resultImageView = findViewById(R.id.resultImageView);
        progressBar = findViewById(R.id.progressBar);
        loadImageButton = findViewById(R.id.loadImageButton);
        capturePhotoButton = findViewById(R.id.capturePhotoButton);
        removeShadowButton = findViewById(R.id.removeShadowButton);
        resetButton = findViewById(R.id.resetButton);
        saveResultButton = findViewById(R.id.saveResultButton);
    }

    private void initializeOpenCv() {
        openCvReady = OpenCVLoader.initLocal();
        if (!openCvReady) {
            showToast(R.string.opencv_initialization_failed);
        }
    }

    private void configureActions() {
        loadImageButton.setOnClickListener(v -> imagePickerLauncher.launch("image/*"));
        capturePhotoButton.setOnClickListener(v -> cameraPreviewLauncher.launch(null));
        removeShadowButton.setOnClickListener(v -> removeShadow());
        resetButton.setOnClickListener(v -> resetImages());
        saveResultButton.setOnClickListener(v -> saveProcessedBitmap());
    }

    private void loadSelectedImage(Uri imageUri) {
        setBusy(true);
        imageExecutor.execute(() -> {
            try {
                Bitmap bitmap = decodeScaledBitmap(imageUri);
                mainHandler.post(() -> {
                    setSelectedBitmap(bitmap);
                    showToast(R.string.image_loaded);
                    setBusy(false);
                });
            } catch (IOException | RuntimeException e) {
                mainHandler.post(() -> {
                    showToast(R.string.image_load_failed);
                    setBusy(false);
                });
            }
        });
    }

    private void setSelectedBitmap(Bitmap bitmap) {
        selectedBitmap = bitmap;
        processedBitmap = null;
        originalImageView.setImageBitmap(selectedBitmap);
        resultImageView.setImageDrawable(null);
    }

    private void removeShadow() {
        if (!openCvReady) {
            showToast(R.string.opencv_initialization_failed);
            return;
        }
        if (selectedBitmap == null) {
            showToast(R.string.no_image_selected);
            return;
        }

        Bitmap inputForProcessing = selectedBitmap.copy(Bitmap.Config.ARGB_8888, false);
        setBusy(true);
        imageExecutor.execute(() -> {
            Bitmap result = null;
            try {
                result = DocumentShadowRemover.removeShadow(inputForProcessing);
                Bitmap finalResult = result;
                mainHandler.post(() -> {
                    processedBitmap = finalResult;
                    resultImageView.setImageBitmap(processedBitmap);
                    showToast(R.string.shadow_removed);
                    setBusy(false);
                });
            } catch (RuntimeException e) {
                if (result != null) {
                    result.recycle();
                }
                mainHandler.post(() -> {
                    showToast(R.string.shadow_removal_failed);
                    setBusy(false);
                });
            } finally {
                inputForProcessing.recycle();
            }
        });
    }

    private void resetImages() {
        selectedBitmap = null;
        processedBitmap = null;
        originalImageView.setImageDrawable(null);
        resultImageView.setImageDrawable(null);
        showToast(R.string.reset_done);
    }

    private void saveProcessedBitmap() {
        if (processedBitmap == null) {
            showToast(R.string.no_result_to_save);
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            writeStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            return;
        }

        Bitmap bitmapToSave = processedBitmap.copy(Bitmap.Config.ARGB_8888, false);
        setBusy(true);
        imageExecutor.execute(() -> {
            try {
                saveBitmapToMediaStore(bitmapToSave);
                mainHandler.post(() -> {
                    showToast(R.string.result_saved);
                    setBusy(false);
                });
            } catch (IOException | SecurityException e) {
                mainHandler.post(() -> {
                    showToast(R.string.result_save_failed);
                    setBusy(false);
                });
            } finally {
                bitmapToSave.recycle();
            }
        });
    }

    private Bitmap decodeScaledBitmap(Uri imageUri) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.Source source = ImageDecoder.createSource(getContentResolver(), imageUri);
            Bitmap decoded = ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                android.util.Size size = info.getSize();
                decoder.setTargetSampleSize(calculateInSampleSize(size.getWidth(), size.getHeight()));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
            return ensureArgb8888(decoded);
        }

        BitmapFactory.Options boundsOptions = new BitmapFactory.Options();
        boundsOptions.inJustDecodeBounds = true;
        try (InputStream boundsStream = getContentResolver().openInputStream(imageUri)) {
            if (boundsStream == null) {
                throw new IOException("Unable to open image");
            }
            BitmapFactory.decodeStream(boundsStream, null, boundsOptions);
        }

        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            throw new IOException("Unsupported image");
        }

        BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
        decodeOptions.inSampleSize = calculateInSampleSize(boundsOptions.outWidth, boundsOptions.outHeight);
        decodeOptions.inPreferredConfig = Bitmap.Config.ARGB_8888;

        try (InputStream decodeStream = getContentResolver().openInputStream(imageUri)) {
            if (decodeStream == null) {
                throw new IOException("Unable to open image");
            }
            Bitmap decoded = BitmapFactory.decodeStream(decodeStream, null, decodeOptions);
            if (decoded == null) {
                throw new IOException("Unsupported image");
            }
            return ensureArgb8888(decoded);
        }
    }

    private int calculateInSampleSize(int width, int height) {
        int inSampleSize = 1;
        while (width / inSampleSize > MAX_IMAGE_DIMENSION
                || height / inSampleSize > MAX_IMAGE_DIMENSION) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }

    private Bitmap ensureArgb8888(Bitmap bitmap) {
        if (bitmap.getConfig() == Bitmap.Config.ARGB_8888) {
            return bitmap;
        }
        Bitmap converted = bitmap.copy(Bitmap.Config.ARGB_8888, false);
        if (converted == null) {
            throw new IllegalStateException("Unable to convert image");
        }
        bitmap.recycle();
        return converted;
    }

    private void saveBitmapToMediaStore(Bitmap bitmap) throws IOException {
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String fileName = "lab6_shadow_removed_" + timeStamp + ".png";

        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Lab6");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
        }

        ContentResolver resolver = getContentResolver();
        Uri imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (imageUri == null) {
            throw new IOException("MediaStore insert failed");
        }

        boolean saved = false;
        try (OutputStream outputStream = resolver.openOutputStream(imageUri)) {
            if (outputStream == null) {
                throw new IOException("Unable to open output stream");
            }
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)) {
                throw new IOException("Bitmap compression failed");
            }
            saved = true;
        } finally {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues pendingValues = new ContentValues();
                pendingValues.put(MediaStore.Images.Media.IS_PENDING, saved ? 0 : 1);
                resolver.update(imageUri, pendingValues, null, null);
            }
            if (!saved) {
                resolver.delete(imageUri, null, null);
            }
        }
    }

    private void setBusy(boolean busy) {
        progressBar.setVisibility(busy ? View.VISIBLE : View.GONE);
        loadImageButton.setEnabled(!busy);
        capturePhotoButton.setEnabled(!busy);
        removeShadowButton.setEnabled(!busy);
        resetButton.setEnabled(!busy);
        saveResultButton.setEnabled(!busy);
        removeShadowButton.setText(busy ? R.string.processing : R.string.remove_shadow);
    }

    private void showToast(int messageResId) {
        Toast.makeText(this, messageResId, Toast.LENGTH_SHORT).show();
    }
}
