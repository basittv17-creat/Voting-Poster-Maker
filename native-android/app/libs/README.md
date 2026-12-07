# Samsung Install Referrer SDK

The official Samsung Install Referrer Library integration guide is available
after signing in to Samsung Developer. Do not download an unverified copy from
a third-party repository.

After obtaining the official SDK package from Samsung, place the approved
library here as one of:

- `samsung-install-referrer.aar`
- `samsung-install-referrer.jar`

The Android Gradle file automatically adds either file to the
`samsungImplementation` configuration only. It is not included in the Play
flavor. The Samsung client uses the documented Samsung package namespace via
reflection so the current CI can build before the library is supplied.

The APK must be tested through an actual Galaxy Store install (Galaxy Store
4.5.20.1 or newer) before referral rewards are enabled for real users.
