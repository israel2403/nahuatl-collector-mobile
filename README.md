
### Android push notifications

To enable Firebase Cloud Messaging in a local build, place the Firebase
configuration for `mx.edu.orizaba.nahuatlcorpus.collector` in
`androidApp/google-services.json`. This file is ignored by Git. Builds without
it still provide the in-app inbox and reminder preference.

## Offline recording catalog

The two JSON:API documents in `composeApp/src/commonMain/composeResources/files/`
provide the fallback when Room has no usable copy. Version 1 uses recording-service's
`V3__catalog_seed.sql` (7 categories and 4 variants). The deployed endpoints require authentication.

To refresh, use an authenticated contributor session to GET both
`/api/v1/catalog/categories` and `/api/v1/catalog/variants`. Save the complete
successful documents as `categories.json` and `variants.json`, preserving IDs,
attributes and sort order. Increment `meta.seedVersion` together in both files.
Check that both lists contain active entries, omit credentials and request headers,
then run `./gradlew :composeApp:testAndroidHostTest :androidApp:assembleDebug`.
