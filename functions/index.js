const { onSchedule } = require("firebase-functions/v2/scheduler");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldPath, FieldValue } = require("firebase-admin/firestore");
const { getStorage } = require("firebase-admin/storage");

initializeApp();

/**
 * Permanently removes archived feed posts after their fixed 30-day retention window.
 * Runs hourly; media objects are deleted before the Firestore parent is removed.
 */
exports.purgeExpiredArchivedFeedPosts = onSchedule("every 1 hours", async () => {
  const db = getFirestore(undefined, process.env.FIRESTORE_DATABASE_ID || "ai-studio-android-kindred-f944b011-98ad-46e8-85f2-0ec16fe0da2b");
  const bucket = getStorage().bucket();
  const now = new Date();
  const expired = await db.collectionGroup("archivedPosts")
    .where("purgeAt", "<=", now)
    .limit(200)
    .get();

  for (const postDoc of expired.docs) {
    const data = postDoc.data();
    const postId = data.postId || postDoc.id;
    const originalPostRef = db.collection("feedPosts").doc(postId);
    const paths = new Set([
      data.mediaStoragePath,
      data.thumbnailStoragePath,
      ...(Array.isArray(data.mediaStoragePaths) ? data.mediaStoragePaths : []),
    ].filter((p) => typeof p === "string" && p.startsWith("users/")));

    for (const path of paths) {
      // The media Worker owns R2/Cloudinary objects. Authenticate as the post owner
      // using a short-lived Firebase ID token so its existing ownership check remains active.
      const apiKey = process.env.FIREBASE_WEB_API_KEY;
      const workerUrl = process.env.KINDRED_MEDIA_API_BASE_URL;
      if (!apiKey || !workerUrl) {
        throw new Error("FIREBASE_WEB_API_KEY and KINDRED_MEDIA_API_BASE_URL must be configured before media cleanup.");
      }
      const customToken = await getAuth().createCustomToken(data.userId);
      const tokenResponse = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:signInWithCustomToken?key=${apiKey}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ token: customToken, returnSecureToken: true }),
      });
      if (!tokenResponse.ok) throw new Error(`Firebase token exchange failed: ${tokenResponse.status}`);
      const tokenBody = await tokenResponse.json();
      const deleteUrl = new URL("/media/object", workerUrl);
      deleteUrl.searchParams.set("key", path);
      const workerResponse = await fetch(deleteUrl, {
        method: "DELETE",
        headers: { Authorization: `Bearer ${tokenBody.idToken}` },
      });
      if (!workerResponse.ok) throw new Error(`Media Worker deletion failed: ${workerResponse.status}`);
      // Also remove any legacy Firebase Storage fallback copy with the same object key.
      await bucket.file(path).delete({ ignoreNotFound: true });
    }

    for (const childName of ["comments", "mediaChunks"]) {
      const childSnap = await originalPostRef.collection(childName).get();
      for (let i = 0; i < childSnap.docs.length; i += 400) {
        const batch = db.batch();
        childSnap.docs.slice(i, i + 400).forEach((doc) => batch.delete(doc.ref));
        await batch.commit();
      }
    }
    await postDoc.ref.delete();
  }
});

/**
 * Removes historical location data from feed posts only. Profile/discovery location
 * documents and their geospatial indexes are deliberately untouched.
 */
exports.sanitizeFeedPostLocationMetadata = onSchedule("every 24 hours", async () => {
  const db = getFirestore(undefined, process.env.FIRESTORE_DATABASE_ID || "ai-studio-android-kindred-f944b011-98ad-46e8-85f2-0ec16fe0da2b");
  const completionRef = db.collection("_systemJobs").doc("postLocationMetadataSanitized");
  if ((await completionRef.get()).exists) return;
  const locationKeys = /^(location|locationLabel|locationName|locationTag|locationTags|locationId|locationMetadata|postLocation|authorLocation|latitude|longitude|lat|lng|gps|gpsCoordinates|gpsLatitude|gpsLongitude|coordinates|locationCoordinates|geo|geoPoint|geopoint|geolocation|geohash|geoHash|geohash3|geohash4|authorCity|authorCountry|city|country|placeId|placeName)$/i;
  for (const collectionName of ["feedPosts", "videoPosts"]) {
    let cursor = null;
    let batch = db.batch();
    let writes = 0;
    while (true) {
      let query = db.collection(collectionName).orderBy(FieldPath.documentId()).limit(300);
      if (cursor) query = query.startAfter(cursor);
      const snapshot = await query.get();
      if (snapshot.empty) break;
      for (const doc of snapshot.docs) {
        const fields = Object.keys(doc.data()).filter((key) => locationKeys.test(key));
        if (fields.length) {
          const removal = {};
          fields.forEach((key) => { removal[key] = FieldValue.delete(); });
          batch.update(doc.ref, removal);
          writes++;
        }
        if (writes >= 400) {
          await batch.commit();
          batch = db.batch();
          writes = 0;
        }
      }
      cursor = snapshot.docs[snapshot.docs.length - 1];
      if (snapshot.size < 300) break;
    }
    if (writes) await batch.commit();
  }
  await completionRef.set({ completedAt: new Date() });
});
