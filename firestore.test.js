const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const ALICE_EMAIL = "alice@example.com";
const BOB_UID = "bob_uid_456";
const BOB_EMAIL = "bob@example.com";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function aliceCtx(verified = true) {
  return testEnv.authenticatedContext(ALICE_UID, {
    email: ALICE_EMAIL,
    email_verified: verified,
  });
}

function bobCtx() {
  return testEnv.authenticatedContext(BOB_UID, {
    email: BOB_EMAIL,
    email_verified: true,
  });
}

function buildDeviceDoc({
  userId = ALICE_UID,
  email = ALICE_EMAIL,
  mobileNumber = "+15551234567",
  accountTier = "ADVANCED",
  deviceId = "dev_parent_1",
  deviceName = "Parent Phone",
  deviceRole = "PARENT",
  pairingApproved = true,
  revoked = false,
  credentialVersion = 1,
  platform = "ANDROID_DEX",
  lastSeenAt = new Date(Date.now() - 2000),
} = {}) {
  return {
    userId,
    email,
    mobileNumber,
    accountTier,
    deviceId,
    deviceName,
    deviceRole,
    pairingApproved,
    revoked,
    credentialVersion,
    platform,
    localIp: "192.168.1.22",
    hostPort: 49152,
    fingerprint: "ABC123",
    online: true,
    batteryPercent: 88,
    activeAppName: "Settings",
    downtimeEnabled: false,
    dailyLimitMinutes: 0,
    screenLocked: false,
    lastSeenAt,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Normal vs Advanced profile validation, email verification, and cross-user isolation", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());

  const unverifiedDb = aliceCtx(false).firestore();
  const past = new Date(Date.now() - 2000);
  await assertFails(
    unverifiedDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      mobileNumber: "",
      accountTier: "NORMAL",
      createdAt: past,
      updatedAt: past,
    })
  );

  const aliceDb = aliceCtx(true).firestore();

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      mobileNumber: "",
      accountTier: "ADVANCED",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      mobileNumber: "",
      accountTier: "NORMAL",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      email: BOB_EMAIL,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      mobileNumber: "+15551234567",
      accountTier: "ADVANCED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  const bobDb = bobCtx().firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Online devices enforce RBAC role, credentialVersion monotonicity, and cross-user isolation", async () => {
  const aliceDb = aliceCtx(true).firestore();
  const bobDb = bobCtx().firestore();
  const past = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("online_devices")
      .doc("dev_parent_1")
      .set(buildDeviceDoc({ deviceId: "dev_parent_1", deviceRole: "PARENT", credentialVersion: 2, lastSeenAt: past }))
  );

  // Reject credentialVersion rollback
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("online_devices")
      .doc("dev_parent_1")
      .update({
        credentialVersion: 1,
        lastSeenAt: new Date(Date.now() - 1000),
      })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("online_devices").get()
  );

  // Reject cross-user list & mismatched email
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("online_devices").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("online_devices")
      .doc("dev_spoof")
      .set(buildDeviceDoc({ email: BOB_EMAIL, deviceId: "dev_spoof", lastSeenAt: past }))
  );
});

test("Parental commands enforce ADVANCED tier, approved PARENT sender, unrevoked target, and terminal status lock", async () => {
  const aliceDb = aliceCtx(true).firestore();
  const past = new Date(Date.now() - 2000);
  const expiresAtMs = Date.now() + 300000;

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      mobileNumber: "",
      accountTier: "NORMAL",
      createdAt: past,
      updatedAt: past,
    })
  );

  // Register approved parent + approved child + revoked child
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("online_devices").doc("parent_1")
      .set(buildDeviceDoc({ deviceId: "parent_1", deviceRole: "PARENT", pairingApproved: true, revoked: false, lastSeenAt: past }))
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("online_devices").doc("child_1")
      .set(buildDeviceDoc({ deviceId: "child_1", deviceName: "Child Tablet", deviceRole: "CHILD", pairingApproved: true, revoked: false, lastSeenAt: past }))
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("online_devices").doc("child_revoked")
      .set(buildDeviceDoc({ deviceId: "child_revoked", deviceName: "Revoked", deviceRole: "CHILD", pairingApproved: true, revoked: true, lastSeenAt: past }))
  );

  // Normal profile cannot send parental commands
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("parental_commands").doc("cmd_1").set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      mobileNumber: "+15551234567",
      targetDeviceId: "child_1",
      senderDeviceId: "parent_1",
      senderRole: "PARENT",
      action: "LOCK_DEVICE",
      status: "PENDING",
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Upgrade to ADVANCED
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      mobileNumber: "+15551234567",
      accountTier: "ADVANCED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Child device cannot issue command even if senderRole claims PARENT
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("parental_commands").doc("cmd_child_sender").set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      mobileNumber: "+15551234567",
      targetDeviceId: "parent_1",
      senderDeviceId: "child_1",
      senderRole: "PARENT",
      action: "LOCK_DEVICE",
      status: "PENDING",
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Cannot target a revoked device
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("parental_commands").doc("cmd_revoked_target").set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      mobileNumber: "+15551234567",
      targetDeviceId: "child_revoked",
      senderDeviceId: "parent_1",
      senderRole: "PARENT",
      action: "LOCK_DEVICE",
      status: "PENDING",
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Approved PARENT -> approved CHILD succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("parental_commands").doc("cmd_ok").set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      mobileNumber: "+15551234567",
      targetDeviceId: "child_1",
      senderDeviceId: "parent_1",
      senderRole: "PARENT",
      action: "LOCK_DEVICE",
      status: "PENDING",
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Transition PENDING -> COMPLETED succeeds; subsequent updates fail
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("parental_commands").doc("cmd_ok").update({
      status: "COMPLETED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("parental_commands").doc("cmd_ok").update({
      status: "PENDING",
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("WebRTC signaling sessions require approved parent/child and audit logs are append-only", async () => {
  const aliceDb = aliceCtx(true).firestore();
  const past = new Date(Date.now() - 2000);
  const expiresAtMs = Date.now() + 600000;

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("online_devices").doc("parent_1")
      .set(buildDeviceDoc({ deviceId: "parent_1", deviceRole: "PARENT", pairingApproved: true, revoked: false, lastSeenAt: past }))
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("online_devices").doc("child_pending")
      .set(buildDeviceDoc({ deviceId: "child_pending", deviceName: "Pending", deviceRole: "CHILD", pairingApproved: false, revoked: false, lastSeenAt: past }))
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("online_devices").doc("child_1")
      .set(buildDeviceDoc({ deviceId: "child_1", deviceName: "Child", deviceRole: "CHILD", pairingApproved: true, revoked: false, lastSeenAt: past }))
  );

  // Unapproved child cannot establish WebRTC session
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("webrtc_sessions").doc("sess_denied").set({
      userId: ALICE_UID,
      parentDeviceId: "parent_1",
      childDeviceId: "child_pending",
      sessionTokenHash: "sha256_0123456789abcdef0123456789",
      status: "OFFERED",
      sdpOffer: "v=0...",
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Approved parent <-> approved child WebRTC offer + answer + close succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("webrtc_sessions").doc("sess_1").set({
      userId: ALICE_UID,
      parentDeviceId: "parent_1",
      childDeviceId: "child_1",
      sessionTokenHash: "sha256_0123456789abcdef0123456789",
      status: "OFFERED",
      sdpOffer: "v=0 offer",
      parentIceCandidates: ["{\"sdpMid\":\"0\",\"sdpMLineIndex\":0,\"candidate\":\"candidate:1\"}"],
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("webrtc_sessions").doc("sess_1").update({
      status: "CONNECTED",
      sdpAnswer: "v=0 answer",
      childIceCandidates: ["{\"sdpMid\":\"0\",\"sdpMLineIndex\":0,\"candidate\":\"candidate:2\"}"],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Audit logs allow create & read, forbid updates
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("audit_logs").doc("log_1").set({
      userId: ALICE_UID,
      eventType: "SESSION_CONNECTED",
      actorDeviceId: "parent_1",
      targetDeviceId: "child_1",
      transportMode: "ONLINE_WEBRTC",
      details: "Connected remote parental viewing over WebRTC.",
      createdAt: past,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("audit_logs").doc("log_1").update({
      details: "Tampered",
    })
  );
});

test("Super Admin role gating, privilege escalation blocks, password hashes, and cross-account global_devices / global_commands", async () => {
  const SUPER_UID = "super_uid_999";
  const SUPER_EMAIL = "marufgoandgain@gmail.com";
  const past = new Date(Date.now() - 2000);
  const expiresAtMs = Date.now() + 300000;

  const aliceDb = aliceCtx(true).firestore();
  const bobDb = bobCtx().firestore();
  const superDb = testEnv.authenticatedContext(SUPER_UID, {
    email: SUPER_EMAIL,
    email_verified: true,
  }).firestore();
  const spoofUnverifiedSuperDb = testEnv.authenticatedContext("spoof_super", {
    email: SUPER_EMAIL,
    email_verified: false,
  }).firestore();

  // Unverified Super Admin email is rejected everywhere
  await assertFails(
    spoofUnverifiedSuperDb.collection("users").doc("spoof_super").set({
      userId: "spoof_super",
      email: SUPER_EMAIL,
      displayName: "Spoof",
      mobileNumber: "+15551112222",
      accountTier: "ADVANCED",
      superAdminEnabled: true,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Regular user Bob CANNOT escalate to superAdminEnabled: true
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      email: BOB_EMAIL,
      displayName: "Bob",
      mobileNumber: "+15552223333",
      accountTier: "ADVANCED",
      advancedPasswordSalt: "U2FsdDEyMzQ=",
      advancedPasswordHash: "SGFzaDEyMzQ=",
      superAdminEnabled: true,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Alice creates valid ADVANCED profile with PBKDF2 salt & hash + offline LAN synced global device
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      mobileNumber: "+15551234567",
      accountTier: "ADVANCED",
      advancedPasswordSalt: "U2FsdDEyMzQ=",
      advancedPasswordHash: "SGFzaDEyMzQ=",
      superAdminEnabled: false,
      createdAt: past,
      updatedAt: past,
    })
  );

  const aliceOfflineGlobalDevice = {
    ...buildDeviceDoc({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      mobileNumber: "+15551234567",
      deviceId: "alice_offline_lan_1",
      deviceName: "Alice Office PC",
      deviceRole: "CHILD",
      platform: "DESKTOP",
      lastSeenAt: past,
    }),
    online: false,
    hostPort: 0,
    networkType: "LAN_PEER",
    isSyncedLanPeer: true,
  };
  await assertSucceeds(
    aliceDb.collection("global_devices").doc("alice_offline_lan_1").set(aliceOfflineGlobalDevice)
  );

  // Bob CANNOT list all global_devices or get Alice's device
  await assertFails(bobDb.collection("global_devices").get());
  await assertFails(bobDb.collection("global_devices").doc("alice_offline_lan_1").get());
  // Bob CAN list his own filtered global_devices
  await assertSucceeds(bobDb.collection("global_devices").where("userId", "==", BOB_UID).get());

  // Super Admin CANNOT enable superAdminEnabled on NORMAL tier
  await assertFails(
    superDb.collection("users").doc(SUPER_UID).set({
      userId: SUPER_UID,
      email: SUPER_EMAIL,
      displayName: "Maruf Super",
      mobileNumber: "",
      accountTier: "NORMAL",
      superAdminEnabled: true,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Super Admin creates ADVANCED profile, unlocks superAdminEnabled: true
  await assertSucceeds(
    superDb.collection("users").doc(SUPER_UID).set({
      userId: SUPER_UID,
      email: SUPER_EMAIL,
      displayName: "Maruf Super",
      mobileNumber: "+15558889999",
      accountTier: "ADVANCED",
      advancedPasswordSalt: "U2FsdFN1cGVy",
      advancedPasswordHash: "SGFzaFN1cGVy",
      superAdminEnabled: true,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    superDb.collection("global_devices").doc("super_admin_phone").set(
      buildDeviceDoc({
        userId: SUPER_UID,
        email: SUPER_EMAIL,
        mobileNumber: "+15558889999",
        deviceId: "super_admin_phone",
        deviceName: "Admin Controller",
        deviceRole: "PARENT",
        lastSeenAt: past,
      })
    )
  );

  // Unlocked Super Admin sees ALL global online & offline devices together and can manage them
  const allGlobal = await assertSucceeds(superDb.collection("global_devices").get());
  if (allGlobal.size < 2) {
    throw new Error(`Expected >= 2 global devices visible to Super Admin, got ${allGlobal.size}`);
  }

  await assertSucceeds(
    superDb.collection("global_devices").doc("alice_offline_lan_1").update({
      downtimeEnabled: true,
      lastSeenAt: new Date(Date.now() - 500),
    })
  );

  // Super Admin dispatches global command to Alice's device; Alice acknowledges COMPLETED
  await assertSucceeds(
    superDb.collection("global_commands").doc("gcmd_1").set({
      targetUserId: ALICE_UID,
      targetDeviceId: "alice_offline_lan_1",
      senderUserId: SUPER_UID,
      senderEmail: SUPER_EMAIL,
      senderDeviceId: "super_admin_phone",
      senderRole: "SUPER_ADMIN",
      action: "ENABLE_DOWNTIME",
      status: "PENDING",
      payloadNote: "Super Admin Policy",
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Bob CANNOT create global_commands even with senderRole == SUPER_ADMIN
  await assertFails(
    bobDb.collection("global_commands").doc("gcmd_bob").set({
      targetUserId: ALICE_UID,
      targetDeviceId: "alice_offline_lan_1",
      senderUserId: BOB_UID,
      senderEmail: BOB_EMAIL,
      senderDeviceId: "bob_dev",
      senderRole: "SUPER_ADMIN",
      action: "LOCK_DEVICE",
      status: "PENDING",
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Alice reads her own pending global_commands and transitions to COMPLETED
  await assertSucceeds(
    aliceDb.collection("global_commands")
      .where("targetUserId", "==", ALICE_UID)
      .where("status", "==", "PENDING")
      .get()
  );
  await assertSucceeds(
    aliceDb.collection("global_commands").doc("gcmd_1").update({
      status: "COMPLETED",
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    aliceDb.collection("global_commands").doc("gcmd_1").update({
      status: "PENDING",
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Super Admin can initiate WebRTC signaling directly to Alice's approved child device
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("online_devices").doc("alice_child_webrtc")
      .set(buildDeviceDoc({
        userId: ALICE_UID,
        email: ALICE_EMAIL,
        mobileNumber: "+15551234567",
        deviceId: "alice_child_webrtc",
        deviceName: "Alice Child Phone",
        deviceRole: "CHILD",
        pairingApproved: true,
        revoked: false,
        lastSeenAt: past,
      }))
  );
  await assertSucceeds(
    superDb.collection("users").doc(ALICE_UID).collection("webrtc_sessions").doc("super_sess_1").set({
      userId: ALICE_UID,
      parentDeviceId: "super_admin_phone",
      childDeviceId: "alice_child_webrtc",
      sessionTokenHash: "sha256_super_0123456789abcdef0123",
      status: "OFFERED",
      sdpOffer: "v=0 offer",
      parentIceCandidates: [],
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("webrtc_sessions").doc("bob_spoof_sess").set({
      userId: ALICE_UID,
      parentDeviceId: "bob_phone",
      childDeviceId: "alice_child_webrtc",
      sessionTokenHash: "sha256_bob_0123456789abcdef012345",
      status: "OFFERED",
      sdpOffer: "v=0 offer",
      parentIceCandidates: [],
      expiresAtMs,
      createdAt: past,
      updatedAt: past,
    })
  );
});

