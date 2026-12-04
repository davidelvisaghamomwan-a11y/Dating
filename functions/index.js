const { onSchedule } = require("firebase-functions/v2/scheduler");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldPath } = require("firebase-admin/firestore");
const { getStorage } = require("firebase-admin/storage");

initializeApp();

/**
 * Permanently removes archived feed posts after their fixed 30-day retention window.
 * Runs daily; Storage paths are deleted before the Firestore parent is removed.
 */
exports.purgeExpiredArchivedFeedPosts = onSchedule("every 1 hours", async () => {
  const db = getFirestore();
  const bucket = getStorage().bucket();
  const now = new Date();
  const expired = await db.collection("feedPosts")
    .where("status", "==", "ARCHIVED")
    .where("purgeAt", "<=", now)
    .limit(200)
    .get();

  for (const postDoc of expired.docs) {
    const data = postDoc.data();
    const paths = new Set([
      data.mediaStoragePath,
      data.thumbnailStoragePath,
      ...(Array.isArray(data.mediaStoragePaths) ? data.mediaStoragePaths : []),
    ].filter((p) => typeof p === "string" && p.startsWith("users/")));

    for (const path of paths) {
      try { await bucket.file(path).delete({ ignoreNotFound: true }); }
      catch (error) { console.error("Archive media cleanup failed", postDoc.id, path, error); }
    }

    for (const childName of ["comments", "mediaChunks"]) {
      const childSnap = await postDoc.ref.collection(childName).get();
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
  const db = getFirestore();
  const snapshot = await db.collection("feedPosts").limit(500).get();
  const locationKeys = /^(location|locationLabel|locationName|locationTag|locationTags|latitude|longitude|lat|lng|gps|gpsCoordinates|coordinates|geohash|geoHash|geohash3|geohash4|authorCity|authorCountry|city|country)$/i;
  let batch = db.batch();
  let writes = 0;
  for (const doc of snapshot.docs) {
    const fields = Object.keys(doc.data()).filter((key) => locationKeys.test(key));
    if (fields.length) {
      const removal = {};
      fields.forEach((key) => { removal[key] = FieldPath.delete(); });
      batch.update(doc.ref, removal);
      writes++;
    }
    if (writes === 400) {
      await batch.commit();
      batch = db.batch();
      writes = 0;
    }
  }
  if (writes) await batch.commit();
});
