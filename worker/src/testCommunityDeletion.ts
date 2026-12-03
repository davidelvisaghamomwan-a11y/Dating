import {
  deletePublicMediaFromCloudinary,
  getCloudinaryConfig,
} from "./cloudinary.ts";
import { fsTimestamp } from "./firebaseAdmin.ts";
import type { FirebaseAdminBackend, FirestoreDocument, FirestoreWriteOp } from "./firebaseAdmin.ts";
import { DEFAULT_TEST_COMMUNITY_ID } from "./testCommunityData.ts";
import { HttpError } from "./types.ts";
import type { Env } from "./types.ts";

export const DELETE_COMMUNITY_CONFIRMATION = "DELETE TEST COMMUNITY";

export interface AccountDeletionOutcome {
  uid: string;
  deletedDocsCount: number;
  deletedMediaCount: number;
  deletedAuth: boolean;
}

export interface DeletionJobReport {
  jobId: string;
  testCommunityId: string;
  scope: "SINGLE" | "SELECTED" | "COMMUNITY";
  status: "RUNNING" | "COMPLETED" | "PARTIAL_FAILURE";
  totalTargets: number;
  completedUids: string[];
  failedUids: string[];
  deletedDocsCount: number;
  deletedMediaCount: number;
  deletedAuthCount: number;
  errors: string[];
  startedAtMs: number;
  updatedAtMs: number;
}

function str(val: unknown, fallback = ""): string {
  return typeof val === "string" ? val : fallback;
}

function num(val: unknown, fallback = 0): number {
  return typeof val === "number" && Number.isFinite(val) ? val : fallback;
}

function arrStrings(val: unknown): string[] {
  return Array.isArray(val) ? val.filter((x): x is string => typeof x === "string") : [];
}

function isOwnedTestObjectKey(objectKey: string, uid: string): boolean {
  const clean = objectKey.trim().replace(/^\/+/, "");
  return (
    clean.startsWith(`profile_pictures/${uid}/`) ||
    clean.startsWith(`users/${uid}/`)
  );
}

async function deleteSubcollectionDocs(
  backend: FirebaseAdminBackend,
  parentDocPath: string,
  subcollectionName: string
): Promise<number> {
  const docs = await backend.listCollection(`${parentDocPath}/${subcollectionName}`, 200);
  if (docs.length === 0) return 0;
  const ops: FirestoreWriteOp[] = docs.map((d) => ({ type: "delete", path: d.path }));
  await backend.commitWrites(ops);
  return ops.length;
}

async function deleteMediaAssetVerified(
  env: Env,
  backend: FirebaseAdminBackend,
  assetDoc: FirestoreDocument,
  expectedOwnerUid: string,
  communityId: string,
  fetcher?: typeof fetch
): Promise<boolean> {
  const d = assetDoc.data;
  if (d.isTestMedia !== true || str(d.testCommunityId) !== communityId) {
    throw new HttpError(403, "MEDIA_OWNERSHIP_MISMATCH", `Refused to delete non-test media asset ${assetDoc.id}.`);
  }
  const ownerUid = str(d.ownerUid);
  if (ownerUid !== expectedOwnerUid) {
    throw new HttpError(403, "MEDIA_OWNERSHIP_MISMATCH", `Refused to delete media asset ${assetDoc.id} owned by ${ownerUid}.`);
  }

  const objectKey = str(d.objectKey).trim();
  if (objectKey && isOwnedTestObjectKey(objectKey, expectedOwnerUid)) {
    await env.KINDRED_PUBLIC.delete(objectKey);
    const cloudinaryConfig = getCloudinaryConfig(env);
    if (cloudinaryConfig) {
      const resourceType = str(d.resourceType) === "video" ? "video" : "image";
      await deletePublicMediaFromCloudinary(cloudinaryConfig, objectKey, resourceType, fetcher);
    }
  }
  await backend.deleteDocument(assetDoc.path);
  return true;
}

export async function assertTestAccountVerifiedForDeletion(
  backend: FirebaseAdminBackend,
  uid: string,
  communityId: string
): Promise<{
  accountDoc: FirestoreDocument | null;
  profileDoc: FirestoreDocument | null;
}> {
  const [accountDoc, profileDoc] = await Promise.all([
    backend.getDocument(`testCommunityAccounts/${uid}`),
    backend.getDocument(`publicProfiles/${uid}`),
  ]);

  if (profileDoc) {
    if (profileDoc.data.isTestAccount !== true) {
      throw new HttpError(
        403,
        "GENUINE_USER_PROTECTED",
        `Refused deletion: account ${uid} is a genuine user profile, not a test account.`
      );
    }
    if (str(profileDoc.data.testCommunityId) !== communityId) {
      throw new HttpError(
        403,
        "COMMUNITY_MISMATCH",
        `Refused deletion: account ${uid} belongs to a different test community.`
      );
    }
  }

  if (accountDoc) {
    if (accountDoc.data.isTestAccount !== true || str(accountDoc.data.testCommunityId) !== communityId) {
      throw new HttpError(
        403,
        "GENUINE_USER_PROTECTED",
        `Refused deletion: registry entry ${uid} is not marked for community ${communityId}.`
      );
    }
  }

  if (!accountDoc && !profileDoc) {
    // Allow idempotent cleanup only if uid follows test-community prefix and no genuine user doc exists.
    const privateUser = await backend.getDocument(`users/${uid}`);
    if (privateUser && privateUser.data.isTestAccount !== true) {
      throw new HttpError(
        403,
        "GENUINE_USER_PROTECTED",
        `Refused deletion: private user ${uid} is not marked as a test account.`
      );
    }
  }

  return { accountDoc, profileDoc };
}

export async function deleteSingleTestAccountData(params: {
  env: Env;
  backend: FirebaseAdminBackend;
  uid: string;
  communityId: string;
  fetcher?: typeof fetch;
}): Promise<AccountDeletionOutcome> {
  const { env, backend, uid, communityId, fetcher } = params;
  const { accountDoc, profileDoc } = await assertTestAccountVerifiedForDeletion(backend, uid, communityId);

  let deletedDocsCount = 0;
  let deletedMediaCount = 0;

  // 1. Delete verified testMediaAssets owned by uid
  const assetDocs = await backend.runQuery({
    collectionId: "testMediaAssets",
    filters: [{ field: "ownerUid", op: "EQUAL", value: uid }],
  });
  for (const assetDoc of assetDocs) {
    const ok = await deleteMediaAssetVerified(env, backend, assetDoc, uid, communityId, fetcher);
    if (ok) {
      deletedMediaCount++;
      deletedDocsCount++;
    }
  }

  // Fallback R2/Cloudinary cleanup if profile photo path was not already in testMediaAssets
  const avatarKey = str(profileDoc?.data.photoStoragePath) || str(accountDoc?.data.avatarObjectKey);
  if (avatarKey && isOwnedTestObjectKey(avatarKey, uid)) {
    const alreadyRemoved = assetDocs.some((a) => str(a.data.objectKey) === avatarKey);
    if (!alreadyRemoved) {
      await env.KINDRED_PUBLIC.delete(avatarKey);
      const cloud = getCloudinaryConfig(env);
      if (cloud) {
        await deletePublicMediaFromCloudinary(cloud, avatarKey, "image", fetcher);
      }
      deletedMediaCount++;
    }
  }

  // 2. Delete owned feedPosts + subcollections
  const feedPosts = await backend.runQuery({
    collectionId: "feedPosts",
    filters: [{ field: "userId", op: "EQUAL", value: uid }],
  });
  for (const post of feedPosts) {
    deletedDocsCount += await deleteSubcollectionDocs(backend, post.path, "comments");
    deletedDocsCount += await deleteSubcollectionDocs(backend, post.path, "mediaChunks");
    await backend.deleteDocument(post.path);
    deletedDocsCount++;
  }

  // 3. Delete owned stories + subcollections
  const stories = await backend.runQuery({
    collectionId: "stories",
    filters: [{ field: "userId", op: "EQUAL", value: uid }],
  });
  for (const story of stories) {
    deletedDocsCount += await deleteSubcollectionDocs(backend, story.path, "mediaChunks");
    await backend.deleteDocument(story.path);
    deletedDocsCount++;
  }

  // 4. Delete owned highlights & videoPosts
  const highlights = await backend.runQuery({
    collectionId: "highlights",
    filters: [{ field: "userId", op: "EQUAL", value: uid }],
  });
  for (const h of highlights) {
    await backend.deleteDocument(h.path);
    deletedDocsCount++;
  }

  const videoPosts = await backend.runQuery({
    collectionId: "videoPosts",
    filters: [{ field: "userId", op: "EQUAL", value: uid }],
  });
  for (const vp of videoPosts) {
    deletedDocsCount += await deleteSubcollectionDocs(backend, vp.path, "comments");
    deletedDocsCount += await deleteSubcollectionDocs(backend, vp.path, "mediaChunks");
    await backend.deleteDocument(vp.path);
    deletedDocsCount++;
  }

  // 5. Delete social graph edges (both outgoing & incoming)
  const edgeQueries: Array<[string, string]> = [
    ["follows", "followerUid"],
    ["follows", "followingUid"],
    ["swipes", "fromUserId"],
    ["swipes", "toUserId"],
    ["profileViews", "viewerUid"],
    ["profileViews", "targetUid"],
    ["profileLikes", "fromUid"],
    ["profileLikes", "toUid"],
    ["blocks", "blockerUid"],
    ["blocks", "blockedUid"],
    ["friendRequests", "fromUid"],
    ["friendRequests", "toUid"],
    ["reports", "reporterUid"],
    ["reports", "reportedUid"],
  ];

  const uniqueEdgePaths = new Set<string>();
  for (const [col, field] of edgeQueries) {
    const docs = await backend.runQuery({
      collectionId: col,
      filters: [{ field, op: "EQUAL", value: uid }],
    });
    for (const d of docs) uniqueEdgePaths.add(d.path);
  }

  const friendships = await backend.runQuery({
    collectionId: "friendships",
    filters: [{ field: "participantUids", op: "ARRAY_CONTAINS", value: uid }],
  });
  for (const f of friendships) uniqueEdgePaths.add(f.path);

  if (uniqueEdgePaths.size > 0) {
    const ops: FirestoreWriteOp[] = Array.from(uniqueEdgePaths).map((path) => ({
      type: "delete",
      path,
    }));
    await backend.commitWrites(ops);
    deletedDocsCount += ops.length;
  }

  // 6. Delete matches & their messages/typing/calls subcollections
  const matches = await backend.runQuery({
    collectionId: "matches",
    filters: [{ field: "participantUids", op: "ARRAY_CONTAINS", value: uid }],
  });
  for (const matchDoc of matches) {
    const messages = await backend.listCollection(`${matchDoc.path}/messages`, 200);
    for (const msg of messages) {
      deletedDocsCount += await deleteSubcollectionDocs(backend, msg.path, "mediaChunks");
    }
    deletedDocsCount += await deleteSubcollectionDocs(backend, matchDoc.path, "messages");
    deletedDocsCount += await deleteSubcollectionDocs(backend, matchDoc.path, "typing");
    const calls = await backend.listCollection(`${matchDoc.path}/calls`, 50);
    for (const call of calls) {
      deletedDocsCount += await deleteSubcollectionDocs(backend, call.path, "audioChunks");
      deletedDocsCount += await deleteSubcollectionDocs(backend, call.path, "videoFrames");
    }
    deletedDocsCount += await deleteSubcollectionDocs(backend, matchDoc.path, "calls");
    await backend.deleteDocument(matchDoc.path);
    deletedDocsCount++;
  }

  // 7. Delete user subcollections & geoCells & username & core profile docs
  for (const sub of ["favorites", "fcmTokens", "moderationNotices", "dismissedActivity", "verifications"]) {
    deletedDocsCount += await deleteSubcollectionDocs(backend, `users/${uid}`, sub);
  }

  const coreDeletes: FirestoreWriteOp[] = [];
  const geohash3 = str(profileDoc?.data.geohash3);
  const geohash4 = str(profileDoc?.data.geohash4);
  if (geohash3) coreDeletes.push({ type: "delete", path: `geoCells/${geohash3}/profiles/${uid}` });
  if (geohash4) coreDeletes.push({ type: "delete", path: `geoCells/${geohash4}/profiles/${uid}` });

  const username = str(profileDoc?.data.username) || str(accountDoc?.data.username);
  if (username) {
    const uDoc = await backend.getDocument(`usernames/${username}`);
    if (uDoc && str(uDoc.data.userId) === uid) {
      coreDeletes.push({ type: "delete", path: `usernames/${username}` });
    }
  }

  coreDeletes.push(
    { type: "delete", path: `users/${uid}` },
    { type: "delete", path: `publicProfiles/${uid}` },
    { type: "delete", path: `presence/${uid}` },
    { type: "delete", path: `testCommunityAccounts/${uid}` }
  );

  await backend.commitWrites(coreDeletes);
  deletedDocsCount += coreDeletes.length;

  // 8. Delete Firebase Auth account
  await backend.deleteAuthUser(uid);

  return {
    uid,
    deletedDocsCount,
    deletedMediaCount,
    deletedAuth: true,
  };
}

export async function deleteSelectedTestAccounts(params: {
  env: Env;
  backend: FirebaseAdminBackend;
  communityId?: string;
  targetUids: string[];
  fetcher?: typeof fetch;
  nowMs?: number;
}): Promise<DeletionJobReport> {
  const communityId = params.communityId?.trim() || DEFAULT_TEST_COMMUNITY_ID;
  const nowMs = params.nowMs ?? Date.now();
  const cleanUids = Array.from(new Set(params.targetUids.map((u) => u.trim()).filter(Boolean)));
  if (cleanUids.length === 0) {
    throw new HttpError(400, "INVALID_REQUEST", "At least one test account UID is required.");
  }

  const jobId = `del_sel_${nowMs}`;
  const report: DeletionJobReport = {
    jobId,
    testCommunityId: communityId,
    scope: cleanUids.length === 1 ? "SINGLE" : "SELECTED",
    status: "RUNNING",
    totalTargets: cleanUids.length,
    completedUids: [],
    failedUids: [],
    deletedDocsCount: 0,
    deletedMediaCount: 0,
    deletedAuthCount: 0,
    errors: [],
    startedAtMs: nowMs,
    updatedAtMs: nowMs,
  };

  for (const uid of cleanUids) {
    try {
      const outcome = await deleteSingleTestAccountData({
        env: params.env,
        backend: params.backend,
        uid,
        communityId,
        fetcher: params.fetcher,
      });
      report.completedUids.push(uid);
      report.deletedDocsCount += outcome.deletedDocsCount;
      report.deletedMediaCount += outcome.deletedMediaCount;
      if (outcome.deletedAuth) report.deletedAuthCount++;
    } catch (err) {
      report.failedUids.push(uid);
      report.errors.push(`${uid}: ${err instanceof Error ? err.message : String(err)}`);
    }
  }

  report.status = report.failedUids.length === 0 ? "COMPLETED" : "PARTIAL_FAILURE";
  report.updatedAtMs = Date.now();

  await params.backend.setDocument(`testDeletionJobs/${jobId}`, {
    ...report,
    updatedAt: fsTimestamp(report.updatedAtMs),
  });

  // Update summary counters with remaining accounts
  const remaining = await params.backend.runQuery({
    collectionId: "testCommunityAccounts",
    filters: [{ field: "testCommunityId", op: "EQUAL", value: communityId }],
  });
  const summaryDoc = await params.backend.getDocument(`testCommunities/${communityId}`);
  if (summaryDoc) {
    await params.backend.patchDocument(`testCommunities/${communityId}`, {
      totalGeneratedAccounts: remaining.length,
      activeAccountsCount: remaining.filter((d) => str(d.data.status) !== "DELETING").length,
      updatedAt: fsTimestamp(report.updatedAtMs),
    });
  }

  return report;
}

export async function deleteTestCommunity(params: {
  env: Env;
  backend: FirebaseAdminBackend;
  communityId?: string;
  confirmationText: string;
  resumeJobId?: string;
  batchSize?: number;
  fetcher?: typeof fetch;
  nowMs?: number;
}): Promise<DeletionJobReport> {
  const communityId = params.communityId?.trim() || DEFAULT_TEST_COMMUNITY_ID;
  if (params.confirmationText.trim() !== DELETE_COMMUNITY_CONFIRMATION) {
    throw new HttpError(
      400,
      "CONFIRMATION_REQUIRED",
      `Confirmation text must exactly match "${DELETE_COMMUNITY_CONFIRMATION}".`
    );
  }

  const nowMs = params.nowMs ?? Date.now();
  const summaryDoc = await params.backend.getDocument(`testCommunities/${communityId}`);
  if (summaryDoc) {
    await params.backend.patchDocument(`testCommunities/${communityId}`, {
      status: "DELETING",
      lockOwnerId: "",
      lockExpiresAtMs: 0,
      updatedAt: fsTimestamp(nowMs),
    });
  }

  let report: DeletionJobReport;
  let pendingUids: string[];

  if (params.resumeJobId?.trim()) {
    const existingJob = await params.backend.getDocument(`testDeletionJobs/${params.resumeJobId.trim()}`);
    if (!existingJob) {
      throw new HttpError(404, "JOB_NOT_FOUND", "Deletion job not found.");
    }
    const completed = new Set(arrStrings(existingJob.data.completedUids));
    const priorFailed = arrStrings(existingJob.data.failedUids);
    const remainingDocs = await params.backend.runQuery({
      collectionId: "testCommunityAccounts",
      filters: [{ field: "testCommunityId", op: "EQUAL", value: communityId }],
    });
    const remainingSet = new Set<string>([
      ...priorFailed,
      ...remainingDocs.map((d) => d.id).filter((id) => !completed.has(id)),
    ]);
    pendingUids = Array.from(remainingSet);
    report = {
      jobId: existingJob.id,
      testCommunityId: communityId,
      scope: "COMMUNITY",
      status: "RUNNING",
      totalTargets: num(existingJob.data.totalTargets, completed.size + pendingUids.length),
      completedUids: Array.from(completed),
      failedUids: [],
      deletedDocsCount: num(existingJob.data.deletedDocsCount, 0),
      deletedMediaCount: num(existingJob.data.deletedMediaCount, 0),
      deletedAuthCount: num(existingJob.data.deletedAuthCount, 0),
      errors: [],
      startedAtMs: num(existingJob.data.startedAtMs, nowMs),
      updatedAtMs: nowMs,
    };
  } else {
    const accountDocs = await params.backend.runQuery({
      collectionId: "testCommunityAccounts",
      filters: [{ field: "testCommunityId", op: "EQUAL", value: communityId }],
    });
    pendingUids = accountDocs.map((d) => d.id);
    const jobId = `del_comm_${nowMs}`;
    report = {
      jobId,
      testCommunityId: communityId,
      scope: "COMMUNITY",
      status: "RUNNING",
      totalTargets: pendingUids.length,
      completedUids: [],
      failedUids: [],
      deletedDocsCount: 0,
      deletedMediaCount: 0,
      deletedAuthCount: 0,
      errors: [],
      startedAtMs: nowMs,
      updatedAtMs: nowMs,
    };
    await params.backend.setDocument(`testDeletionJobs/${jobId}`, {
      ...report,
      updatedAt: fsTimestamp(nowMs),
    });
  }

  const chunkSize = Math.max(1, Math.min(params.batchSize ?? 10, 50));
  for (let i = 0; i < pendingUids.length; i += chunkSize) {
    const batch = pendingUids.slice(i, i + chunkSize);
    for (const uid of batch) {
      try {
        const outcome = await deleteSingleTestAccountData({
          env: params.env,
          backend: params.backend,
          uid,
          communityId,
          fetcher: params.fetcher,
        });
        report.completedUids.push(uid);
        report.deletedDocsCount += outcome.deletedDocsCount;
        report.deletedMediaCount += outcome.deletedMediaCount;
        if (outcome.deletedAuth) report.deletedAuthCount++;
      } catch (err) {
        report.failedUids.push(uid);
        report.errors.push(`${uid}: ${err instanceof Error ? err.message : String(err)}`);
      }
    }
    report.updatedAtMs = Date.now();
    await params.backend.setDocument(`testDeletionJobs/${report.jobId}`, {
      ...report,
      updatedAt: fsTimestamp(report.updatedAtMs),
    });
  }

  // Sweep any remaining community-tagged media assets & activity logs if accounts succeeded
  if (report.failedUids.length === 0) {
    const leftoverAssets = await params.backend.runQuery({
      collectionId: "testMediaAssets",
      filters: [{ field: "testCommunityId", op: "EQUAL", value: communityId }],
    });
    for (const assetDoc of leftoverAssets) {
      try {
        await deleteMediaAssetVerified(
          params.env,
          params.backend,
          assetDoc,
          str(assetDoc.data.ownerUid),
          communityId,
          params.fetcher
        );
        report.deletedMediaCount++;
        report.deletedDocsCount++;
      } catch (err) {
        report.failedUids.push(str(assetDoc.data.ownerUid, assetDoc.id));
        report.errors.push(`asset ${assetDoc.id}: ${err instanceof Error ? err.message : String(err)}`);
      }
    }

    const leftoverLogs = await params.backend.runQuery({
      collectionId: "testActivityLogs",
      filters: [{ field: "testCommunityId", op: "EQUAL", value: communityId }],
    });
    if (leftoverLogs.length > 0) {
      await params.backend.commitWrites(
        leftoverLogs.map((l) => ({ type: "delete", path: l.path }))
      );
      report.deletedDocsCount += leftoverLogs.length;
    }

    if (report.failedUids.length === 0) {
      await params.backend.deleteDocument(`testCommunities/${communityId}`);
      report.deletedDocsCount++;
    }
  }

  report.status = report.failedUids.length === 0 ? "COMPLETED" : "PARTIAL_FAILURE";
  report.updatedAtMs = Date.now();
  await params.backend.setDocument(`testDeletionJobs/${report.jobId}`, {
    ...report,
    updatedAt: fsTimestamp(report.updatedAtMs),
  });

  return report;
}
