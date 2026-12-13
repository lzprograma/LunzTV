# TV Box debug signing

The `tvboxDebug` variant uses the repository-local `ci/lunztv-tvbox-debug.keystore`
with alias `lunztv-tvbox-debug`. This identity is for debug builds only; it is not
the production release certificate. Keep the keystore and its password confined
to this development branch and never publish it as a production signing key.

The CI signs debug APKs with APK Signature Schemes v1, v2 and v3, then verifies
all three schemes, 16 KB ZIP alignment, Android TV manifest declarations and
the four packaged ABIs before uploading artifacts.
