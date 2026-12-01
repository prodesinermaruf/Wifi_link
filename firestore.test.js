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

  // Reject ADVANCED account without valid mobile number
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

  // Allow NORMAL account with Google email only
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

  // Reject email spoofing
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      email: BOB_EMAIL,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Upgrade NORMAL -> ADVANCED with valid mobile number
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      mobileNumber: "+15551234567",
      accountTier: "ADVANCED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user access denied
  const bobDb = bobCtx().firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Online devices subcollection enforces owner email/mobile isolation and platform enum", async () => {
  const aliceDb = aliceCtx(true).firestore();
  const bobDb = bobCtx().firestore();
  const past = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("online_devices")
      .doc("dev_pixel_1")
      .set({
        userId: ALICE_UID,
        email: ALICE_EMAIL,
        mobileNumber: "+15551234567",
        accountTier: "ADVANCED",
        deviceId: "dev_pixel_1",
        deviceName: "Parent Phone",
        platform: "ANDROID_DEX",
        localIp: "192.168.1.22",
        hostPort: 49152,
        fingerprint: "ABC123",
        online: true,
        batteryPercent: 88,
        activeAppName: "Settings",
        downtimeEnabled: false,
        dailyLimitMinutes: 0,
        screenLocked: false,
        lastSeenAt: past,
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
      .set({
        userId: ALICE_UID,
        email: BOB_EMAIL,
        mobileNumber: "+15551234567",
        accountTier: "ADVANCED",
        deviceId: "dev_spoof",
        deviceName: "Spoof",
        platform: "ANDROID_PHONE",
        hostPort: 49152,
        fingerprint: "XYZ",
        online: true,
        downtimeEnabled: false,
        dailyLimitMinutes: 0,
        screenLocked: false,
        lastSeenAt: past,
      })
  );
});

test("Parental commands require ADVANCED profile with matching mobile number and lock terminal status", async () => {
  const aliceDb = aliceCtx(true).firestore();
  const past = new Date(Date.now() - 2000);

  // Normal profile cannot send parental commands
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
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("parental_commands")
      .doc("cmd_1")
      .set({
        userId: ALICE_UID,
        email: ALICE_EMAIL,
        mobileNumber: "+15551234567",
        targetDeviceId: "child_1",
        senderDeviceId: "parent_1",
        action: "LOCK_DEVICE",
        status: "PENDING",
        createdAt: past,
        updatedAt: past,
      })
  );

  // Upgrade to ADVANCED with mobile number
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      mobileNumber: "+15551234567",
      accountTier: "ADVANCED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Mismatched mobile number still fails
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("parental_commands")
      .doc("cmd_bad_phone")
      .set({
        userId: ALICE_UID,
        email: ALICE_EMAIL,
        mobileNumber: "+19998887777",
        targetDeviceId: "child_1",
        senderDeviceId: "parent_1",
        action: "LOCK_DEVICE",
        status: "PENDING",
        createdAt: past,
        updatedAt: past,
      })
  );

  // Matching Google email + mobile number succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("parental_commands")
      .doc("cmd_ok")
      .set({
        userId: ALICE_UID,
        email: ALICE_EMAIL,
        mobileNumber: "+15551234567",
        targetDeviceId: "child_1",
        senderDeviceId: "parent_1",
        action: "LOCK_DEVICE",
        status: "PENDING",
        createdAt: past,
        updatedAt: past,
      })
  );

  // Transition PENDING -> COMPLETED succeeds; subsequent updates fail (terminal lock)
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("parental_commands")
      .doc("cmd_ok")
      .update({
        status: "COMPLETED",
        updatedAt: new Date(Date.now() - 500),
      })
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("parental_commands")
      .doc("cmd_ok")
      .update({
        status: "PENDING",
        updatedAt: new Date(Date.now() - 200),
      })
  );
});
