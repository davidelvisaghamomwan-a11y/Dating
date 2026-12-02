import assert from "node:assert/strict";
import test from "node:test";

const liveBaseUrl = process.env.KINDRED_LIVE_WORKER_URL?.trim().replace(/\/+$/, "");

test(
  "Live Worker endpoint verification (/health, upload auth, and public/private delivery guards)",
  { skip: !liveBaseUrl },
  async () => {
    const healthRes = await fetch(`${liveBaseUrl}/health`);
    const healthText = await healthRes.text();
    console.log("LIVE /health status:", healthRes.status, "body:", healthText);
    assert.equal(healthRes.status, 200, `Expected HTTP 200 from /health, got ${healthRes.status}: ${healthText}`);
    const health = JSON.parse(healthText) as Record<string, unknown>;
    assert.equal(health.ok, true);

    const uploadUnauthRes = await fetch(`${liveBaseUrl}/media/upload`, {
      method: "POST",
      headers: {
        "X-Object-Key": "profile_pictures/probe/test.jpg",
        "Content-Type": "image/jpeg",
      },
      body: new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x01, 0xff, 0xd9]),
    });
    const uploadUnauthText = await uploadUnauthRes.text();
    console.log("LIVE /media/upload (no auth) status:", uploadUnauthRes.status, "body:", uploadUnauthText);
    assert.equal(uploadUnauthRes.status, 401);

    const uploadBadTokenRes = await fetch(`${liveBaseUrl}/media/upload`, {
      method: "POST",
      headers: {
        Authorization: "Bearer invalid.jwt.token",
        "X-Object-Key": "profile_pictures/probe/test.jpg",
        "Content-Type": "image/jpeg",
      },
      body: new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x01, 0xff, 0xd9]),
    });
    const uploadBadTokenText = await uploadBadTokenRes.text();
    console.log("LIVE /media/upload (bad token) status:", uploadBadTokenRes.status, "body:", uploadBadTokenText);
    assert.equal(uploadBadTokenRes.status, 401);

    const publicMissingRes = await fetch(
      `${liveBaseUrl}/media/public/users/probe/feed_posts/nonexistent_smoke_probe.jpg`
    );
    const publicMissingText = await publicMissingRes.text();
    console.log("LIVE /media/public (missing object) status:", publicMissingRes.status, "body:", publicMissingText);
    assert.equal(publicMissingRes.status, 404);

    const publicPrivateLeakRes = await fetch(
      `${liveBaseUrl}/media/public/users/probe/chat_media/m1/nonexistent_smoke_probe.jpg`
    );
    const publicPrivateLeakText = await publicPrivateLeakRes.text();
    console.log(
      "LIVE /media/public (private category block) status:",
      publicPrivateLeakRes.status,
      "body:",
      publicPrivateLeakText
    );
    assert.equal(publicPrivateLeakRes.status, 403);

    const privateUnauthRes = await fetch(
      `${liveBaseUrl}/media/private/users/probe/chat_media/m1/nonexistent_smoke_probe.jpg`
    );
    const privateUnauthText = await privateUnauthRes.text();
    console.log("LIVE /media/private (no auth) status:", privateUnauthRes.status, "body:", privateUnauthText);
    assert.equal(privateUnauthRes.status, 401);
  }
);
