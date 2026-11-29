const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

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

test("Unauthenticated user cannot read or write providers, sessions, or messages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/providers`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/sessions`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/providers`).doc("p1").set({
      userId: ALICE_UID,
      name: "Groq",
      providerType: "OPENAI_COMPATIBLE",
      baseUrl: "https://api.groq.com/openai/v1",
      apiKey: "test",
      modelName: "llama-3.3-70b-versatile",
      priority: 1,
      active: true,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, list, update, and delete ProviderConfig with valid bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/providers`).doc("prov_1").set({
      userId: ALICE_UID,
      name: "KitMit Free Gemini",
      providerType: "FIREBASE_AI",
      baseUrl: "",
      apiKey: "",
      modelName: "gemini-3.8-flash",
      priority: 1,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/providers`).get());

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/providers`).doc("prov_1").update({
      priority: 25,
      active: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject out-of-range priority (>1000)
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/providers`).doc("prov_1").update({
      priority: 1001,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/providers`).doc("prov_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject @DocumentId `id` field injection and Ghost Fields
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/providers`).doc("prov_2").set({
      id: "prov_2",
      userId: ALICE_UID,
      name: "Groq",
      providerType: "OPENAI_COMPATIBLE",
      baseUrl: "https://api.groq.com/openai/v1",
      apiKey: "key",
      modelName: "llama-3.3-70b-versatile",
      priority: 2,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/providers`).doc("prov_3").set({
      userId: ALICE_UID,
      name: "Groq",
      providerType: "OPENAI_COMPATIBLE",
      baseUrl: "https://api.groq.com/openai/v1",
      apiKey: "key",
      modelName: "llama-3.3-70b-versatile",
      priority: 2,
      active: true,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/providers`).doc("prov_1").delete());
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's providers, sessions, and messages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/sessions`).doc("sess_1").set({
      userId: ALICE_UID,
      title: "Kotlin Help",
      lastMessagePreview: "Hello",
      lastModelUsed: "gemini-3.8-flash",
      messageCount: 1,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(bobDb.collection(`users/${ALICE_UID}/sessions`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/sessions`).doc("sess_1").get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/sessions`).doc("sess_1").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/sessions/sess_1/messages`).doc("msg_1").set({
      userId: BOB_UID,
      sessionId: "sess_1",
      role: "user",
      content: "Spoof",
      providerName: "",
      modelUsed: "",
      fallbackNote: "",
      createdAt: created,
    })
  );
});

test("Owner can create sessions and messages in batch and individually, and reject orphaned messages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Orphan message (parent session does not exist) must fail
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/sessions/missing_sess/messages`).doc("msg_orphan").set({
      userId: ALICE_UID,
      sessionId: "missing_sess",
      role: "user",
      content: "Hello",
      providerName: "",
      modelUsed: "",
      fallbackNote: "",
      createdAt: created,
    })
  );

  // Atomic batch write creating session + first message succeeds with existsAfter
  const batch = aliceDb.batch();
  const sessRef = aliceDb.collection(`users/${ALICE_UID}/sessions`).doc("sess_batch");
  const msgRef = aliceDb.collection(`users/${ALICE_UID}/sessions/sess_batch/messages`).doc("msg_1");
  batch.set(sessRef, {
    userId: ALICE_UID,
    title: "Batch Chat",
    lastMessagePreview: "Hi KitMit",
    lastModelUsed: "",
    messageCount: 1,
    createdAt: created,
    updatedAt: created,
  });
  batch.set(msgRef, {
    userId: ALICE_UID,
    sessionId: "sess_batch",
    role: "user",
    content: "Hi KitMit",
    providerName: "",
    modelUsed: "",
    fallbackNote: "",
    createdAt: created,
  });
  await assertSucceeds(batch.commit());

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/sessions/sess_batch/messages`).get());

  // Messages are immutable (update denied)
  await assertFails(
    msgRef.update({
      content: "Tampered",
    })
  );
});
