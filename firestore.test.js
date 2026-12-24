const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const PASTOR_UID = "pastor_123";
const MEMBER_UID = "member_456";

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

test("Unauthenticated users cannot read or write events, prayers, or announcements", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("events").where("visibility", "==", "congregation").get());
  await assertFails(unauthDb.collection("prayers").where("visibility", "==", "congregation").get());
  await assertFails(unauthDb.collection("announcements").where("visibility", "==", "congregation").get());
});

test("Event lifecycle: owner create, filtered query, member RSVP increment, non-owner edit rejection", async () => {
  const pastorDb = testEnv.authenticatedContext(PASTOR_UID).firestore();
  const memberDb = testEnv.authenticatedContext(MEMBER_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    pastorDb.collection("events").doc("event_1").set({
      userId: PASTOR_UID,
      visibility: "congregation",
      title: "Sunday Worship",
      description: "Morning celebration",
      category: "Service",
      date: "Sunday, Dec 20",
      time: "10:00 AM",
      location: "Main Sanctuary",
      organizer: "Pastor John",
      status: "SCHEDULED",
      capacity: 250,
      rsvpCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Filtered query succeeds; unfiltered query fails
  await assertSucceeds(memberDb.collection("events").where("visibility", "==", "congregation").get());
  await assertFails(memberDb.collection("events").get());

  // Member can RSVP (+1) and write their own RSVP doc
  await assertSucceeds(
    memberDb.collection("events").doc("event_1").update({
      rsvpCount: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    memberDb.collection("events").doc("event_1").collection("rsvps").doc(MEMBER_UID).set({
      userId: MEMBER_UID,
      attending: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Member cannot edit event title or delete another user's event
  await assertFails(
    memberDb.collection("events").doc("event_1").update({
      title: "Hijacked Title",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(memberDb.collection("events").doc("event_1").delete());

  // Owner can edit event details
  await assertSucceeds(
    pastorDb.collection("events").doc("event_1").update({
      status: "LIVE",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Prayer Wall lifecycle: create, increment prayerCount, owner mark answered", async () => {
  const memberDb = testEnv.authenticatedContext(MEMBER_UID).firestore();
  const pastorDb = testEnv.authenticatedContext(PASTOR_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    memberDb.collection("prayers").doc("prayer_1").set({
      userId: MEMBER_UID,
      visibility: "congregation",
      authorName: "Grace",
      title: "Healing for Family",
      content: "Please pray for strength and recovery.",
      category: "Healing",
      prayerCount: 0,
      answered: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    pastorDb.collection("prayers").doc("prayer_1").update({
      prayerCount: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    memberDb.collection("prayers").doc("prayer_1").update({
      answered: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Announcements: create with valid schema and filtered read", async () => {
  const pastorDb = testEnv.authenticatedContext(PASTOR_UID).firestore();
  const memberDb = testEnv.authenticatedContext(MEMBER_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    pastorDb.collection("announcements").doc("ann_1").set({
      userId: PASTOR_UID,
      visibility: "congregation",
      title: "Schedule Update",
      message: "Youth night moves to 6:30 PM.",
      priority: "URGENT",
      createdAt: now,
    })
  );

  await assertSucceeds(memberDb.collection("announcements").where("visibility", "==", "congregation").get());
  await assertFails(memberDb.collection("announcements").get());
});

test("StudyProfile: user can create/update own study profile; cannot read or mutate another user's profile", async () => {
  const pastorDb = testEnv.authenticatedContext(PASTOR_UID).firestore();
  const memberDb = testEnv.authenticatedContext(MEMBER_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    memberDb.collection("users").doc(MEMBER_UID).set({
      userId: MEMBER_UID,
      studyPoints: 0,
      lessonsCompleted: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    memberDb.collection("users").doc(MEMBER_UID).update({
      studyPoints: 25,
      lessonsCompleted: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(pastorDb.collection("users").doc(MEMBER_UID).get());
  await assertFails(pastorDb.collection("users").doc(MEMBER_UID).update({ studyPoints: 999, updatedAt: new Date(Date.now() - 500) }));
});

test("Ministry Shop: member dropship listing, seller order fulfillment, and Common Assistance Pool", async () => {
  const pastorDb = testEnv.authenticatedContext(PASTOR_UID, { email: "Info@willoftheson.com", email_verified: true }).firestore();
  const memberDb = testEnv.authenticatedContext(MEMBER_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    memberDb.collection("shop_items").doc("item_1").set({
      userId: MEMBER_UID,
      visibility: "congregation",
      sellerName: "Grace Member",
      name: "Custom Faith Tote (Dropship)",
      description: "Printed and shipped on demand.",
      category: "Apparel",
      fulfillmentType: "DROPSHIP",
      supplierName: "Printful Ministry Press",
      shippingEstimate: "4-6 business days",
      priceCents: 2400,
      stockCount: 50,
      poolSharePercent: 10,
      inStock: true,
      featured: false,
      productUrl: "https://www.willoftheson.com/shop",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(pastorDb.collection("shop_items").where("visibility", "==", "congregation").get());

  await assertSucceeds(
    pastorDb.collection("shop_orders").doc("order_1").set({
      userId: PASTOR_UID,
      sellerUserId: MEMBER_UID,
      customerName: "Pastor John",
      customerEmail: "Info@willoftheson.com",
      itemsSummary: "1x Custom Faith Tote (Dropship)",
      totalCents: 2400,
      poolContributionCents: 240,
      itemCount: 1,
      fulfillmentMethod: "Dropship Delivery",
      shippingAddress: "123 Grace Way",
      paymentGatewayUrl: "https://www.willoftheson.com/shop",
      status: "PENDING",
      notes: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(memberDb.collection("shop_orders").where("sellerUserId", "==", MEMBER_UID).get());
  await assertSucceeds(memberDb.collection("shop_orders").doc("order_1").update({ status: "SHIPPED", updatedAt: new Date(Date.now() - 500) }));

  await assertSucceeds(
    memberDb.collection("pool_requests").doc("need_1").set({
      userId: MEMBER_UID,
      visibility: "congregation",
      requesterName: "Grace Member",
      title: "Groceries for the week",
      description: "Need support while between shifts.",
      category: "Groceries",
      requestedCents: 10000,
      fundedCents: 0,
      status: "OPEN",
      paymentLink: "https://www.willoftheson.com",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    pastorDb.collection("pool_requests").doc("need_1").update({
      fundedCents: 5000,
      status: "OPEN",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(
    pastorDb.collection("pool_contributions").doc("contrib_1").set({
      userId: PASTOR_UID,
      visibility: "congregation",
      contributorName: "Pastor John",
      targetRequestId: "need_1",
      targetTitle: "Groceries for the week",
      amountCents: 5000,
      sourceType: "MEMBER_PLEDGE",
      gatewayNote: "Sent via Ministry Giving Portal",
      createdAt: now,
    })
  );
});


