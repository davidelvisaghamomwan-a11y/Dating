import assert from "node:assert/strict";
import test from "node:test";
import {
  clearGoogleAuthCacheForTests,
  createGoogleServiceAccountJwtAssertion,
  getGoogleServiceAccountAccessToken,
  parseGoogleServiceAccountCredentials,
} from "../src/googleAuth.ts";
import {
  DEFAULT_KINDRED_PACKAGE_NAME,
  InMemoryPurchaseTokenStore,
  verifyAndClaimGooglePlaySubscription,
} from "../src/googlePlayBilling.ts";
import { HttpError } from "../src/types.ts";
import type { Env, R2BucketLike } from "../src/types.ts";

const noopR2 = {} as R2BucketLike;

function bytesToBase64(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary);
}

function base64UrlToBytes(input: string): Uint8Array {
  const padded = input.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - (input.length % 4)) % 4);
  const binary = atob(padded);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

async function generateServiceAccountFixture() {
  const keyPair = (await crypto.subtle.generateKey(
    {
      name: "RSASSA-PKCS1-v1_5",
      modulusLength: 2048,
      publicExponent: new Uint8Array([1, 0, 1]),
      hash: "SHA-256",
    },
    true,
    ["sign", "verify"]
  )) as CryptoKeyPair;

  const exportedKey = await crypto.subtle.exportKey("pkcs8", keyPair.privateKey);
  if (!(exportedKey instanceof ArrayBuffer)) {
    throw new Error("Expected ArrayBuffer from PKCS#8 key export.");
  }
  const pkcs8 = new Uint8Array(exportedKey);
  const b64 = bytesToBase64(pkcs8);
  const lines = b64.match(/.{1,64}/g)?.join("\n") ?? b64;
  const privateKeyPem = `-----BEGIN PRIVATE KEY-----\n${lines}\n-----END PRIVATE KEY-----`;
  const clientEmail = "kindred-play-verifier@gen-lang-client-0075373033.iam.gserviceaccount.com";

  return {
    publicKey: keyPair.publicKey,
    clientEmail,
    privateKeyPem,
    serviceAccountJson: JSON.stringify({
      type: "service_account",
      project_id: "gen-lang-client-0075373033",
      client_email: clientEmail,
      private_key: privateKeyPem,
      token_uri: "https://oauth2.googleapis.com/token",
    }),
  };
}

function makeEnv(serviceAccountJson: string, overrides: Partial<Env> = {}): Env {
  return {
    KINDRED_PUBLIC: noopR2,
    FIREBASE_PROJECT_ID: "gen-lang-client-0075373033",
    GOOGLE_SERVICE_ACCOUNT_JSON: serviceAccountJson,
    GOOGLE_PLAY_PACKAGE_NAME: DEFAULT_KINDRED_PACKAGE_NAME,
    GOOGLE_PLAY_ALLOW_TEST_PURCHASES: "true",
    ...overrides,
  };
}

async function expectHttpError(promise: Promise<unknown>, expectedStatus: number, expectedCode: string) {
  let caught: unknown;
  try {
    await promise;
  } catch (err) {
    caught = err;
  }
  assert.ok(caught instanceof HttpError, `Expected HttpError(${expectedStatus}, ${expectedCode}), got ${String(caught)}`);
  assert.equal(caught.status, expectedStatus);
  assert.equal(caught.code, expectedCode);
  return caught;
}

test("Service account authentication signs RS256 JWT assertion, caches OAuth2 tokens, and rejects unsafe configs", async () => {
  clearGoogleAuthCacheForTests();
  const fixture = await generateServiceAccountFixture();
  const nowSec = 1_765_000_000;

  // 1. Escaped \n PEM in split env secrets works cleanly
  const splitEnv = makeEnv("", {
    GOOGLE_SERVICE_ACCOUNT_JSON: undefined,
    GOOGLE_SERVICE_ACCOUNT_EMAIL: fixture.clientEmail,
    GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY: fixture.privateKeyPem.replace(/\n/g, "\\n"),
  });
  const parsed = parseGoogleServiceAccountCredentials(splitEnv);
  assert.equal(parsed.clientEmail, fixture.clientEmail);
  assert.ok(parsed.privateKeyPem.includes("\n"));

  // 2. Reject SSRF / non-Google token_uri
  assert.throws(
    () =>
      parseGoogleServiceAccountCredentials(
        makeEnv(
          JSON.stringify({
            client_email: fixture.clientEmail,
            private_key: fixture.privateKeyPem,
            token_uri: "http://127.0.0.1:8080/token",
          })
        )
      ),
    (err: unknown) => err instanceof HttpError && err.code === "SERVER_MISCONFIGURED"
  );

  // 3. Reject legacy PKCS#1 PEM cleanly
  assert.throws(
    () =>
      parseGoogleServiceAccountCredentials(
        makeEnv(
          JSON.stringify({
            client_email: fixture.clientEmail,
            private_key: "-----BEGIN RSA PRIVATE KEY-----\nAAAA\n-----END RSA PRIVATE KEY-----",
          })
        )
      ),
    (err: unknown) => err instanceof HttpError && err.code === "SERVER_MISCONFIGURED"
  );

  // 4. Sign real JWT assertion and verify signature + claims cryptographically
  const jwt = await createGoogleServiceAccountJwtAssertion(
    parsed,
    ["https://www.googleapis.com/auth/androidpublisher"],
    nowSec
  );
  const [encHeader, encPayload, encSig] = jwt.split(".");
  assert.ok(encHeader && encPayload && encSig);
  const payload = JSON.parse(new TextDecoder().decode(base64UrlToBytes(encPayload))) as Record<string, unknown>;
  assert.equal(payload.iss, fixture.clientEmail);
  assert.equal(payload.aud, "https://oauth2.googleapis.com/token");
  assert.equal(payload.scope, "https://www.googleapis.com/auth/androidpublisher");
  assert.equal(payload.iat, nowSec);
  assert.equal(payload.exp, nowSec + 3600);

  const sigValid = await crypto.subtle.verify(
    { name: "RSASSA-PKCS1-v1_5" },
    fixture.publicKey,
    base64UrlToBytes(encSig),
    new TextEncoder().encode(`${encHeader}.${encPayload}`)
  );
  assert.equal(sigValid, true);

  // 5. OAuth2 token exchange caches token until safety margin and refreshes afterwards
  let oauthCalls = 0;
  let currentNow = nowSec;
  const mockFetch: typeof fetch = async (input, init) => {
    assert.equal(String(input), "https://oauth2.googleapis.com/token");
    assert.equal(init?.method, "POST");
    oauthCalls++;
    return new Response(
      JSON.stringify({
        access_token: `ya29.mock-token-${oauthCalls}`,
        expires_in: 3600,
        token_type: "Bearer",
      }),
      { status: 200, headers: { "Content-Type": "application/json" } }
    );
  };

  const env = makeEnv(fixture.serviceAccountJson);
  const token1 = await getGoogleServiceAccountAccessToken(env, {
    scopes: ["https://www.googleapis.com/auth/androidpublisher"],
    nowSec: () => currentNow,
    fetcher: mockFetch,
  });
  const token2 = await getGoogleServiceAccountAccessToken(env, {
    scopes: ["https://www.googleapis.com/auth/androidpublisher"],
    nowSec: () => currentNow + 3000,
    fetcher: mockFetch,
  });
  assert.equal(token1, "ya29.mock-token-1");
  assert.equal(token2, "ya29.mock-token-1");
  assert.equal(oauthCalls, 1);

  // Advance inside 60s expiry safety margin -> forces refresh
  currentNow = nowSec + 3550;
  const token3 = await getGoogleServiceAccountAccessToken(env, {
    scopes: ["https://www.googleapis.com/auth/androidpublisher"],
    nowSec: () => currentNow,
    fetcher: mockFetch,
  });
  assert.equal(token3, "ya29.mock-token-2");
  assert.equal(oauthCalls, 2);

  // 6. Sanitized error if OAuth fails (must not contain private key material)
  const failingFetch: typeof fetch = async () =>
    new Response(JSON.stringify({ error: "invalid_grant", error_description: "Invalid JWT Signature" }), {
      status: 400,
    });
  const err = await expectHttpError(
    getGoogleServiceAccountAccessToken(env, {
      scopes: ["https://www.googleapis.com/auth/androidpublisher"],
      nowSec: () => currentNow,
      fetcher: failingFetch,
      bypassCache: true,
    }),
    502,
    "GOOGLE_AUTH_FAILED"
  );
  assert.equal(err.message.includes("BEGIN PRIVATE KEY"), false);
});

test("Validates all 4 Blue Tick SKUs via Google Play subscriptionsv2 with package, base plan, and expiry checks", async () => {
  clearGoogleAuthCacheForTests();
  const fixture = await generateServiceAccountFixture();
  const nowSec = 1_765_000_000;
  const futureExpiryIso = new Date((nowSec + 30 * 86400) * 1000).toISOString();

  const skus = [
    { productId: "kindred_verified_monthly", basePlanId: "monthly-standard", expectedPlanId: "monthly_blue", expectedTier: "BLUE_MONTHLY" },
    { productId: "kindred_verified_quarterly", basePlanId: "quarterly-plus", expectedPlanId: "quarterly_blue", expectedTier: "BLUE_QUARTERLY" },
    { productId: "kindred_verified_annual", basePlanId: "annual-creator", expectedPlanId: "annual_blue", expectedTier: "BLUE_ANNUAL" },
    { productId: "kindred_verified_eur199", basePlanId: "starter-eur199", expectedPlanId: "starter_eur199", expectedTier: "BLUE_STARTER" },
  ];

  const env = makeEnv(fixture.serviceAccountJson, {
    GOOGLE_PLAY_ALLOWED_BASE_PLANS_JSON: JSON.stringify({
      kindred_verified_monthly: ["monthly-standard"],
      kindred_verified_quarterly: ["quarterly-plus"],
      kindred_verified_annual: ["annual-creator"],
      kindred_verified_eur199: ["starter-eur199"],
    }),
  });
  const tokenStore = new InMemoryPurchaseTokenStore();

  for (const [idx, sku] of skus.entries()) {
    let seenPlayUrl = "";
    const mockFetch: typeof fetch = async (input) => {
      const url = String(input);
      if (url === "https://oauth2.googleapis.com/token") {
        return new Response(JSON.stringify({ access_token: "ya29.play-access", expires_in: 3600 }), {
          status: 200,
        });
      }
      if (url.startsWith("https://androidpublisher.googleapis.com/")) {
        seenPlayUrl = url;
        return new Response(
          JSON.stringify({
            kind: "androidpublisher#subscriptionPurchaseV2",
            regionCode: "US",
            startTime: new Date((nowSec - 120) * 1000).toISOString(),
            subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
            latestOrderId: `GPA.1000-2000-3000-0000${idx}`,
            acknowledgementState: "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED",
            lineItems: [
              {
                productId: sku.productId,
                expiryTime: futureExpiryIso,
                autoRenewingPlan: { autoRenewEnabled: true },
                offerDetails: { basePlanId: sku.basePlanId },
              },
            ],
          }),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      throw new Error(`Unexpected URL ${url}`);
    };

    const verified = await verifyAndClaimGooglePlaySubscription(
      env,
      {
        uid: `user_${idx}`,
        packageName: DEFAULT_KINDRED_PACKAGE_NAME,
        productId: sku.productId,
        purchaseToken: `play-purchase-token-${idx}-valid-123456`,
        expectedBasePlanId: sku.basePlanId,
      },
      { fetcher: mockFetch, nowSec: () => nowSec, tokenStore }
    );

    assert.equal(
      seenPlayUrl,
      `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${DEFAULT_KINDRED_PACKAGE_NAME}/purchases/subscriptionsv2/tokens/play-purchase-token-${idx}-valid-123456`
    );
    assert.equal(verified.planId, sku.expectedPlanId);
    assert.equal(verified.tier, sku.expectedTier);
    assert.equal(verified.basePlanId, sku.basePlanId);
    assert.equal(verified.subscriptionState, "SUBSCRIPTION_STATE_ACTIVE");
    assert.equal(verified.acknowledged, true);
    assert.equal(verified.autoRenewEnabled, true);
    assert.equal(verified.claimStatus, "CLAIMED");
    assert.equal(verified.expiryTimeMs, (nowSec + 30 * 86400) * 1000);
    assert.match(verified.tokenHash, /^[0-9a-f]{64}$/);
  }
});

test("Rejects invalid inputs, mismatched package/product/basePlan, expired, pending, cancelled, and disallowed test purchases", async () => {
  clearGoogleAuthCacheForTests();
  const fixture = await generateServiceAccountFixture();
  const nowSec = 1_765_000_000;
  const futureExpiryIso = new Date((nowSec + 86400) * 1000).toISOString();
  const pastExpiryIso = new Date((nowSec - 10) * 1000).toISOString();

  let playResponsePayload: Record<string, unknown> = {};
  let playStatus = 200;

  const mockFetch: typeof fetch = async (input) => {
    const url = String(input);
    if (url === "https://oauth2.googleapis.com/token") {
      return new Response(JSON.stringify({ access_token: "ya29.play-access", expires_in: 3600 }), {
        status: 200,
      });
    }
    return new Response(JSON.stringify(playResponsePayload), { status: playStatus });
  };

  const env = makeEnv(fixture.serviceAccountJson);
  const baseInput = {
    uid: "user_1",
    packageName: DEFAULT_KINDRED_PACKAGE_NAME,
    productId: "kindred_verified_monthly",
    purchaseToken: "valid_token_abc1234567890",
  };

  // Mismatched package name
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(
      env,
      { ...baseInput, packageName: "com.evil.clone" },
      { fetcher: mockFetch, nowSec: () => nowSec }
    ),
    403,
    "PACKAGE_NAME_MISMATCH"
  );

  // Unknown product ID
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(
      env,
      { ...baseInput, productId: "free_blue_tick_hack" },
      { fetcher: mockFetch, nowSec: () => nowSec }
    ),
    400,
    "INVALID_PRODUCT_ID"
  );

  // Malformed / traversal token
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(
      env,
      { ...baseInput, purchaseToken: "../../other/endpoint" },
      { fetcher: mockFetch, nowSec: () => nowSec }
    ),
    400,
    "INVALID_PURCHASE_TOKEN"
  );

  // Google Play 404
  playStatus = 404;
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(env, baseInput, { fetcher: mockFetch, nowSec: () => nowSec }),
    404,
    "PURCHASE_NOT_FOUND"
  );
  playStatus = 200;

  // Pending subscription
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_PENDING",
    latestOrderId: "GPA.111",
    lineItems: [{ productId: "kindred_verified_monthly", expiryTime: futureExpiryIso, offerDetails: { basePlanId: "monthly" } }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(env, baseInput, { fetcher: mockFetch, nowSec: () => nowSec }),
    402,
    "PURCHASE_PENDING"
  );

  // Cancelled subscription
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_CANCELED",
    latestOrderId: "GPA.112",
    canceledStateContext: { userInitiatedCancellation: {} },
    lineItems: [{ productId: "kindred_verified_monthly", expiryTime: futureExpiryIso, offerDetails: { basePlanId: "monthly" } }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(env, baseInput, { fetcher: mockFetch, nowSec: () => nowSec }),
    409,
    "PURCHASE_CANCELED"
  );

  // Active state but canceledStateContext present -> reject
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    latestOrderId: "GPA.113",
    canceledStateContext: { userInitiatedCancellation: {} },
    lineItems: [{ productId: "kindred_verified_monthly", expiryTime: futureExpiryIso, offerDetails: { basePlanId: "monthly" } }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(env, baseInput, { fetcher: mockFetch, nowSec: () => nowSec }),
    409,
    "PURCHASE_CANCELED"
  );

  // Expired state
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_EXPIRED",
    latestOrderId: "GPA.114",
    lineItems: [{ productId: "kindred_verified_monthly", expiryTime: futureExpiryIso, offerDetails: { basePlanId: "monthly" } }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(env, baseInput, { fetcher: mockFetch, nowSec: () => nowSec }),
    410,
    "PURCHASE_EXPIRED"
  );

  // Expired timestamp even when state claims ACTIVE
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    latestOrderId: "GPA.115",
    lineItems: [{ productId: "kindred_verified_monthly", expiryTime: pastExpiryIso, offerDetails: { basePlanId: "monthly" } }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(env, baseInput, { fetcher: mockFetch, nowSec: () => nowSec }),
    410,
    "PURCHASE_EXPIRED"
  );

  // Product mismatch in lineItems
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    latestOrderId: "GPA.116",
    lineItems: [{ productId: "kindred_verified_annual", expiryTime: futureExpiryIso, offerDetails: { basePlanId: "annual" } }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(env, baseInput, { fetcher: mockFetch, nowSec: () => nowSec }),
    409,
    "PRODUCT_ID_MISMATCH"
  );

  // Missing basePlanId
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    latestOrderId: "GPA.117",
    lineItems: [{ productId: "kindred_verified_monthly", expiryTime: futureExpiryIso }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(env, baseInput, { fetcher: mockFetch, nowSec: () => nowSec }),
    400,
    "MISSING_BASE_PLAN"
  );

  // Disallowed basePlanId via env config
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    latestOrderId: "GPA.118",
    lineItems: [{ productId: "kindred_verified_monthly", expiryTime: futureExpiryIso, offerDetails: { basePlanId: "legacy-discount" } }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(
      makeEnv(fixture.serviceAccountJson, {
        GOOGLE_PLAY_ALLOWED_BASE_PLANS_JSON: JSON.stringify({ kindred_verified_monthly: ["monthly-standard"] }),
      }),
      baseInput,
      { fetcher: mockFetch, nowSec: () => nowSec }
    ),
    403,
    "DISALLOWED_BASE_PLAN"
  );

  // Obfuscated external account mismatch
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    latestOrderId: "GPA.119",
    externalAccountIdentifiers: { obfuscatedExternalAccountId: "another_user_uid" },
    lineItems: [{ productId: "kindred_verified_monthly", expiryTime: futureExpiryIso, offerDetails: { basePlanId: "monthly" } }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(env, baseInput, { fetcher: mockFetch, nowSec: () => nowSec }),
    403,
    "ACCOUNT_MISMATCH"
  );

  // Test purchase rejected when GOOGLE_PLAY_ALLOW_TEST_PURCHASES=false
  playResponsePayload = {
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    latestOrderId: "GPA.120",
    testPurchase: {},
    lineItems: [{ productId: "kindred_verified_monthly", expiryTime: futureExpiryIso, offerDetails: { basePlanId: "monthly" } }],
  };
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(
      makeEnv(fixture.serviceAccountJson, { GOOGLE_PLAY_ALLOW_TEST_PURCHASES: "false" }),
      baseInput,
      { fetcher: mockFetch, nowSec: () => nowSec }
    ),
    403,
    "TEST_PURCHASE_NOT_ALLOWED"
  );
});

test("Rejects token reuse across users, concurrent replay races, revoked tokens, and superseded linked tokens", async () => {
  clearGoogleAuthCacheForTests();
  const fixture = await generateServiceAccountFixture();
  const nowSec = 1_765_000_000;
  const futureExpiryIso = new Date((nowSec + 86400) * 1000).toISOString();
  const env = makeEnv(fixture.serviceAccountJson);
  const tokenStore = new InMemoryPurchaseTokenStore();

  let linkedToken: string | undefined;
  let activeProductId = "kindred_verified_monthly";
  let activeBasePlanId = "monthly-standard";

  const mockFetch: typeof fetch = async (input) => {
    const url = String(input);
    if (url === "https://oauth2.googleapis.com/token") {
      return new Response(JSON.stringify({ access_token: "ya29.play-access", expires_in: 3600 }), {
        status: 200,
      });
    }
    return new Response(
      JSON.stringify({
        subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
        latestOrderId: "GPA.9999-8888-7777-0001",
        linkedPurchaseToken: linkedToken,
        lineItems: [
          {
            productId: activeProductId,
            expiryTime: futureExpiryIso,
            offerDetails: { basePlanId: activeBasePlanId },
          },
        ],
      }),
      { status: 200 }
    );
  };

  // Concurrent race between User A and User B for the exact same purchase token
  const [raceA, raceB] = await Promise.allSettled([
    verifyAndClaimGooglePlaySubscription(
      env,
      {
        uid: "user_A",
        productId: "kindred_verified_monthly",
        purchaseToken: "concurrent_shared_token_0001",
      },
      { fetcher: mockFetch, nowSec: () => nowSec, tokenStore }
    ),
    verifyAndClaimGooglePlaySubscription(
      env,
      {
        uid: "user_B",
        productId: "kindred_verified_monthly",
        purchaseToken: "concurrent_shared_token_0001",
      },
      { fetcher: mockFetch, nowSec: () => nowSec, tokenStore }
    ),
  ]);

  const settled = [
    { uid: "user_A", result: raceA },
    { uid: "user_B", result: raceB },
  ];
  const winners = settled.filter((entry) => entry.result.status === "fulfilled");
  const losers = settled.filter((entry) => entry.result.status === "rejected");

  assert.equal(winners.length, 1);
  assert.equal(losers.length, 1);
  const winnerUid = winners[0].uid;
  const loserUid = losers[0].uid;
  const loserReason = (losers[0].result as PromiseRejectedResult).reason;
  assert.ok(loserReason instanceof HttpError);
  assert.equal(loserReason.code, "TOKEN_ALREADY_CLAIMED");

  // Loser still cannot replay the token sequentially
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(
      env,
      {
        uid: loserUid,
        productId: "kindred_verified_monthly",
        purchaseToken: "concurrent_shared_token_0001",
      },
      { fetcher: mockFetch, nowSec: () => nowSec, tokenStore }
    ),
    409,
    "TOKEN_ALREADY_CLAIMED"
  );

  // Strict non-idempotent replay by winner rejects
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(
      env,
      {
        uid: winnerUid,
        productId: "kindred_verified_monthly",
        purchaseToken: "concurrent_shared_token_0001",
        allowSameUserIdempotency: false,
      },
      { fetcher: mockFetch, nowSec: () => nowSec, tokenStore }
    ),
    409,
    "TOKEN_REUSED"
  );

  // Idempotent restore by winner succeeds with ALREADY_OWNED
  const restored = await verifyAndClaimGooglePlaySubscription(
    env,
    {
      uid: winnerUid,
      productId: "kindred_verified_monthly",
      purchaseToken: "concurrent_shared_token_0001",
      allowSameUserIdempotency: true,
    },
    { fetcher: mockFetch, nowSec: () => nowSec, tokenStore }
  );
  assert.equal(restored.claimStatus, "ALREADY_OWNED");

  // Upgrade with linkedPurchaseToken supersedes old token
  linkedToken = "concurrent_shared_token_0001";
  activeProductId = "kindred_verified_annual";
  activeBasePlanId = "annual-creator";
  const upgraded = await verifyAndClaimGooglePlaySubscription(
    env,
    {
      uid: winnerUid,
      productId: "kindred_verified_annual",
      purchaseToken: "upgraded_annual_token_0002",
    },
    { fetcher: mockFetch, nowSec: () => nowSec, tokenStore }
  );
  assert.equal(upgraded.claimStatus, "CLAIMED");

  // Replaying the superseded token must fail
  linkedToken = undefined;
  activeProductId = "kindred_verified_monthly";
  activeBasePlanId = "monthly-standard";
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(
      env,
      {
        uid: winnerUid,
        productId: "kindred_verified_monthly",
        purchaseToken: "concurrent_shared_token_0001",
      },
      { fetcher: mockFetch, nowSec: () => nowSec, tokenStore }
    ),
    409,
    "TOKEN_SUPERSEDED"
  );

  // Revoked token cannot be reused
  await tokenStore.markTokenStatus(upgraded.tokenHash, "REVOKED");
  activeProductId = "kindred_verified_annual";
  activeBasePlanId = "annual-creator";
  await expectHttpError(
    verifyAndClaimGooglePlaySubscription(
      env,
      {
        uid: winnerUid,
        productId: "kindred_verified_annual",
        purchaseToken: "upgraded_annual_token_0002",
      },
      { fetcher: mockFetch, nowSec: () => nowSec, tokenStore }
    ),
    409,
    "TOKEN_REVOKED"
  );
});
