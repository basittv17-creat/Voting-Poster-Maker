# Internet access and background-removal model download

The native Android app's `main` branch declares `android.permission.INTERNET`. This is a normal install-time permission and does not show a runtime permission dialog.

The permission is needed so Google ML Kit subject segmentation can obtain its model when it is not already present on the device. The model is managed by ML Kit / Google Play services. The app processes the selected poster photo locally; it does not send the image to our own server. Once the model is available, segmentation can be used without downloading it again, subject to the SDK's cache/model lifecycle.

The app still does not request broad storage, camera, microphone or location permissions. Existing photo access and editing behavior is unchanged.

## Device checks still required

1. Install on a device where the model has not previously been downloaded.
2. Enable Wi-Fi or mobile data, open Background Remover, and allow time for the model download.
3. Try a person photo and verify that the cutout is produced.
4. Enable Airplane Mode and retry after the model has been obtained.
5. On a fresh device with no model and no network, confirm that the app reports a useful failure instead of appearing to hang.

Internet permission makes the download possible; it does not guarantee delivery on every device or network. ML Kit SDK availability, Google Play services, network access and provider behavior still matter.

The signed-candidate workflow explicitly permits INTERNET while continuing to reject broad media/storage, camera, microphone and location permissions.
