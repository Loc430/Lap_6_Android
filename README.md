# CS4153.Q24.CTTT Lab 06

- Student ID: `23521181`
- Course: `CS4153.Q24.CTTT`
- Lab: `Lab 06`

This repository contains two separate Android Studio projects:

- `Ex1_FaceDetection`
- `Ex2_DocumentShadowRemoval`

Each project should be opened and run separately in Android Studio.

## 1. Ex1_FaceDetection

### Purpose
Detect faces in a selected image using OpenCV on Android.

### Main features
- Choose an image from the gallery.
- Preview the selected image.
- Detect faces using OpenCV Haar Cascade.
- Draw rectangles around detected faces.
- Show status text and loading indicator during processing.

### How to run
1. Open `Ex1_FaceDetection` in Android Studio.
2. Let Gradle sync and build the project.
3. Run the app on an Android device or emulator.
4. Tap `Choose Image`.
5. Select a photo that contains one or more faces.
6. Tap `Detect Face`.

### Expected screenshot
- The app screen shows the selected image with green rectangles around detected faces and a result message such as `Detected 1 face(s)`.

## 2. Ex2_DocumentShadowRemoval

### Purpose
Remove shadows from a document or book photo using OpenCV image processing.

### Main features
- Choose a document image from the gallery.
- Capture a document photo using the camera.
- Show `Original Image` and `Processed Image` previews.
- Run shadow removal in the background.
- Resize large images safely before processing.
- Show progress and status messages.

### How to run
1. Open `Ex2_DocumentShadowRemoval` in Android Studio.
2. Let Gradle sync and build the project.
3. Run the app on an Android device or emulator.
4. Tap `Choose Document Image` or `Take Photo`.
5. Select or capture a document image that contains visible shadow.
6. Tap `Remove Shadow`.

### Expected screenshot
- The app screen shows the original document image in the first preview and the processed shadow-reduced result in the second preview.

## 3. OpenCV Setup Notes

- Both projects use OpenCV Android SDK integration in the Android app module.
- OpenCV must be loaded successfully before image processing starts.
- The apps initialize OpenCV before running face detection or document shadow removal.
- If OpenCV fails to load, processing features should not run.

## 4. Demo Checklist

- [ ] Face detection screenshot
- [ ] Original document image screenshot
- [ ] Shadow removal result screenshot
