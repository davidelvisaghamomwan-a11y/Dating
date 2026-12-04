# Kindred scheduled functions

The archive cleanup requires these runtime environment variables:

- `FIREBASE_WEB_API_KEY`: the Firebase project's public Web API key (used only to exchange a short-lived Admin-created custom token for an ID token).
- `KINDRED_MEDIA_API_BASE_URL`: the deployed Kindred media Worker base URL, e.g. `https://<your-worker>.workers.dev`.
- `FIRESTORE_DATABASE_ID`: defaults to the named Kindred database configured in `firebase.json`.

Copy `functions/.env.example` to `functions/.env`, fill in both values, and deploy with `firebase deploy --only functions,firestore:indexes`. Grant the Functions runtime service account permission to sign custom tokens (Service Account Token Creator on itself) if token exchange reports a signing-permission error. The cleanup uses the post owner's short-lived Firebase identity when calling the existing `DELETE /media/object` endpoint, so the Worker ownership check remains enforced. If media cleanup fails, the scheduled invocation fails before deleting the Firestore post, allowing a later retry.

Archived posts are stored in the owner's private `users/{uid}/archivedPosts` collection; the original `feedPosts/{postId}` document is removed while archived, and its comments/media chunks remain inaccessible to other users until restore or expiry. The legacy location sanitizer only touches `feedPosts` and `videoPosts`; it does not change `publicProfiles`, private user location data, stories, or discovery indexes.
