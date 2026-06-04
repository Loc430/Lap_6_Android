package com.lab06clone.clearscan.camera;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.util.List;

public final class CameraHelper {
    public static final String FILE_PROVIDER_AUTHORITY = "com.lab06clone.clearscan.fileprovider";

    private final Context context;

    public CameraHelper(Context context) {
        this.context = context;
    }

    public Uri createCameraImageUri() throws IOException {
        File cameraImageDirectory = getCameraImageDirectory();
        if (!cameraImageDirectory.exists() && !cameraImageDirectory.mkdirs()) {
            throw new IOException("Unable to create camera image directory.");
        }

        File imageFile = File.createTempFile(
                "clearscan_capture_",
                ".jpg",
                cameraImageDirectory
        );

        return FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, imageFile);
    }

    public Intent buildCameraCaptureIntent(Uri captureUri, String captureLabel) {
        Intent cameraIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        cameraIntent.putExtra(MediaStore.EXTRA_OUTPUT, captureUri);
        cameraIntent.setClipData(ClipData.newUri(
                context.getContentResolver(),
                captureLabel,
                captureUri
        ));
        cameraIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        return cameraIntent;
    }

    public boolean canHandleCameraIntent(Intent cameraIntent) {
        return cameraIntent.resolveActivity(context.getPackageManager()) != null;
    }

    public void grantCameraUriPermissions(Intent cameraIntent, Uri captureUri) {
        int uriPermissionFlags =
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        List<ResolveInfo> resolvedActivities = context.getPackageManager().queryIntentActivities(
                cameraIntent,
                PackageManager.MATCH_DEFAULT_ONLY
        );

        for (ResolveInfo resolvedActivity : resolvedActivities) {
            context.grantUriPermission(
                    resolvedActivity.activityInfo.packageName,
                    captureUri,
                    uriPermissionFlags
            );
        }
    }

    public void revokeCameraUriPermissions(Uri captureUri) {
        context.revokeUriPermission(
                captureUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        );
    }

    private File getCameraImageDirectory() {
        File externalPicturesDirectory = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (externalPicturesDirectory != null) {
            return new File(externalPicturesDirectory, "camera_captures");
        }
        return new File(context.getFilesDir(), "camera_captures");
    }
}
