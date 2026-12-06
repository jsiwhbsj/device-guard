const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_guard_123";
const BOB_UID = "bob_attacker_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

function validProfile(uid, ts) {
  return {
    userId: uid,
    email: "alice@example.com",
    displayName: "Alice",
    pinConfigured: true,
    pinLength: 4,
    biometricEnabled: true,
    intruderThreshold: 3,
    autoAlarmOnIntruder: true,
    motionGuardArmed: false,
    simGuardArmed: true,
    usbGuardArmed: true,
    batteryGuardArmed: true,
    lowBatteryThreshold: 15,
    appLockEnabled: true,
    alertEmail: "alice@example.com",
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated requests to all Device Guard paths are denied", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID, ts)));
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("security_events").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("emergency_contacts").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("backups").get());
});

test("Owner can create, read, and partially update UserSecurityProfile; ghost fields and cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID, ts)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Partial update of armed flags succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      motionGuardArmed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable createdAt tamper fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read/write fails
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ motionGuardArmed: false, updatedAt: new Date(Date.now() - 500) }));
});

test("Security events, location history, emergency contacts, email alerts, and backups enforce ownership and schema", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 2000);

  // Security event create & list
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("security_events").doc("evt_1").set({
      userId: ALICE_UID,
      category: "INTRUDER",
      severity: "CRITICAL",
      title: "Failed PIN Unlock",
      details: "3 incorrect PIN attempts detected",
      photoPath: "/data/user/0/app/files/intruders/intruder_1.jpg",
      latitude: 37.421998,
      longitude: -122.084,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("security_events").get());

  // Reject @DocumentId 'id' inside payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("security_events").doc("evt_bad").set({
      id: "evt_bad",
      userId: ALICE_UID,
      category: "INTRUDER",
      severity: "CRITICAL",
      title: "Bad ID",
      details: "Contains id key",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Location history
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("location_history").doc("loc_1").set({
      userId: ALICE_UID,
      latitude: 37.421998,
      longitude: -122.084,
      accuracyMeters: 12.5,
      provider: "fused",
      address: "Mountain View, CA",
      triggerSource: "MANUAL_CHECK",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("location_history").get());

  // Emergency contacts
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("emergency_contacts").doc("contact_1").set({
      userId: ALICE_UID,
      name: "Tajuddin Support",
      phone: "+15550100",
      email: "alert@example.com",
      relationship: "Family",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("emergency_contacts").get());

  // Email alerts
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("email_alerts").doc("alert_1").set({
      userId: ALICE_UID,
      recipientEmail: "alice@example.com",
      subject: "Device Guard Intruder Alert",
      body: "Unauthorized PIN attempt detected.",
      eventCategory: "INTRUDER",
      deliveryStatus: "QUEUED_IN_CLOUD",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Encrypted backup (immutable after creation)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("bak_1").set({
      userId: ALICE_UID,
      label: "Vault Backup",
      ciphertextBase64: "YWJjZGVm",
      ivBase64: "MTIzNDU2Nzg5MDEy",
      saltBase64: "c2FsdDEyMzQ1Njc4",
      algorithm: "AES-256-GCM",
      itemCount: 5,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("bak_1").update({
      label: "Tampered",
    })
  );

  // Cross-user isolation check
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("security_events").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("backups").doc("bak_1").get());
});
