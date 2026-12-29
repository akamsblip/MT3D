# MT3D — MotionTrace 3D

Android 10+ app that records phone inertial sensor data and renders an estimated relative XYZ trajectory as a rotatable 3D line.

## Current prototype
The initial source snapshot is stored in `MotionTrace3D-source.zip` (see repository Releases/Files once added). It contains the Android Studio project, Kotlin sources, OpenGL ES renderer and an Android Actions workflow.

## Accuracy
This prototype integrates linear acceleration and therefore accumulates drift. It does not provide reliable absolute position tracking. A future tracking mode should fuse camera-based visual odometry / ARCore with IMU data.

## Build
Open the extracted `MotionTrace3D` folder in Android Studio, or run:
`gradle --no-daemon assembleDebug`
