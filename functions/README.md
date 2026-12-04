# Kindred scheduled functions

The archive cleanup requires these runtime environment variables:

- `FIREBASE_WEB_API_KEY`: the Firebase project's public Web API key (used only to exchange a short-lived Admin-created custom token for an ID token).
- `KINDRED_MEDIA_API_BASE_URL`: the deployed Kindred media Worker base URL, e.g. `https://<your-worker>.workers.dev`.

Deploy with `firebase deploy --only functions,firestore:indexes` after setting both variables in the Functions runtime environment. The cleanup uses the post owner's short-lived Firebase identity when calling the existing `DELETE /media/object` endpoint, so the Worker ownership check remains enforced. If media cleanup fails, the scheduled invocation fails before deleting the Firestore post, allowing a later retry.

The legacy location sanitizer only touches documents in `feedPosts`; it does not change `publicProfiles`, private user location data, or discovery indexes.
