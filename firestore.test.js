const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_trader_01";
const BOB_UID = "bob_trader_02";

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

test("Unauthenticated user cannot read or write journal, tradeHistory, or watchlist", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("journalEntries").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("tradeHistory").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("preferences").doc("watchlist").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("journalEntries").doc("ORD_1001").set({
      userId: ALICE_UID,
      tradeKey: "ORD_1001",
      symbol: "XAUUSD",
      direction: "BUY",
      setupTags: ["Breakout"],
      disciplineTags: ["Followed Plan"],
      rating: 5,
      notes: "Clean setup",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner can create, update, list, and delete valid TradeJournalEntry; invalid payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);

  const entryRef = aliceDb.collection("users").doc(ALICE_UID).collection("journalEntries").doc("SC_ORD_101");

  await assertSucceeds(
    entryRef.set({
      userId: ALICE_UID,
      tradeKey: "SC_ORD_101",
      symbol: "XAUUSD",
      direction: "BUY",
      setupTags: ["Side Candle", "Breakout"],
      disciplineTags: ["Followed Plan"],
      rating: 4,
      notes: "Entered on clean candle close with strict SL.",
      createdAt: created,
      updatedAt: created,
    })
  );

  // List subcollection (mirrors observeJournalEntries)
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("journalEntries").get());

  // Partial update mutable fields while preserving createdAt
  await assertSucceeds(
    entryRef.update({
      setupTags: ["Side Candle", "Trend"],
      rating: 5,
      notes: "Moved SL to breakeven and hit TP.",
      updatedAt: updated,
    })
  );

  // Reject mutating immutable createdAt
  await assertFails(
    entryRef.update({
      createdAt: updated,
      updatedAt: updated,
    })
  );

  // Reject shadow/ghost field or @DocumentId 'id'
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("journalEntries").doc("SC_ORD_102").set({
      id: "SC_ORD_102",
      userId: ALICE_UID,
      tradeKey: "SC_ORD_102",
      symbol: "BTCUSDT",
      direction: "SELL",
      setupTags: [],
      disciplineTags: [],
      rating: 3,
      notes: "Ghost id field",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future tampered timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("journalEntries").doc("SC_ORD_103").set({
      userId: ALICE_UID,
      tradeKey: "SC_ORD_103",
      symbol: "EURUSD",
      direction: "BUY",
      setupTags: [],
      disciplineTags: [],
      rating: 3,
      notes: "Future timestamp",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(entryRef.delete());
});

test("Owner can backup and list closed trades; cross-user access is strictly denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 4000);

  const tradeRef = aliceDb.collection("users").doc(ALICE_UID).collection("tradeHistory").doc("PAPER_9001");
  await assertSucceeds(
    tradeRef.set({
      userId: ALICE_UID,
      brokerOrderId: "PAPER_9001",
      symbol: "BTCUSDT",
      direction: "BUY",
      lotSize: 0.05,
      entryPrice: 91250.5,
      exitPrice: 91800.0,
      realizedPnlUsd: 27.48,
      strategyName: "Manual Order",
      openedAtEpochMs: Date.now() - 60000,
      closedAtEpochMs: Date.now() - 5000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("tradeHistory").get());

  // Cross-user isolation: Bob cannot read or overwrite Alice's trades
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("tradeHistory").doc("PAPER_9001").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("tradeHistory").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("tradeHistory").doc("PAPER_9001").update({
      realizedPnlUsd: 999999.0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can sync watchlist favorites; invalid prefId or oversized lists fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 3000);
  const watchRef = aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("watchlist");

  await assertSucceeds(
    watchRef.set({
      userId: ALICE_UID,
      favoriteSymbols: ["XAUUSD", "BTCUSDT", "EURUSD"],
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    watchRef.update({
      favoriteSymbols: ["XAUUSD", "BTCUSDT", "EURUSD", "NAS100"],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject arbitrary preference document ID
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("admin_flags").set({
      userId: ALICE_UID,
      favoriteSymbols: ["XAUUSD"],
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Owner can CRUD valid TradingBotCloud, create immutable BotVersionSnapshot, and record BotRunSummary; cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const created = new Date(Date.now() - 4000);
  const updated = new Date(Date.now() - 1000);

  const botRef = aliceDb.collection("users").doc(ALICE_UID).collection("bots").doc("bot_101");
  await assertSucceeds(
    botRef.set({
      userId: ALICE_UID,
      botId: "bot_101",
      name: "EMA Crossover Bot",
      description: "MT5 Python Bot",
      language: "PYTHON_MT5_BOT",
      instrumentsCsv: "XAUUSD,EURUSD",
      timeframe: "5m",
      code: "class MyBot(Bot):\n    def on_bar(self, bar):\n        pass",
      executionMode: "PAPER_TRADING",
      lotSize: 0.05,
      stopLossPoints: 250.0,
      takeProfitPoints: 500.0,
      requireStopLoss: true,
      maxOpenTrades: 3,
      maxDailyLossUsd: 250.0,
      versionNumber: 1,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid update preserving createdAt
  await assertSucceeds(
    botRef.update({
      name: "EMA Crossover v2",
      versionNumber: 2,
      updatedAt: updated,
    })
  );

  // Reject unauthenticated or cross-user read/write
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("bots").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("bots").doc("bot_101").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("bots").doc("bot_101").update({
      name: "Hijacked",
      updatedAt: updated,
    })
  );

  // Immutable BotVersionSnapshot
  const verRef = aliceDb.collection("users").doc(ALICE_UID).collection("botVersions").doc("bot_101_v1");
  await assertSucceeds(
    verRef.set({
      userId: ALICE_UID,
      versionId: "bot_101_v1",
      botId: "bot_101",
      versionNumber: 1,
      botName: "EMA Crossover Bot",
      language: "PYTHON_MT5_BOT",
      code: "class MyBot(Bot):\n    def on_bar(self, bar):\n        pass",
      changeNote: "Initial template save",
      createdAt: created,
    })
  );
  // Updating an immutable version snapshot must fail
  await assertFails(verRef.update({ changeNote: "Tampered history" }));

  // BotRunSummary
  const runRef = aliceDb.collection("users").doc(ALICE_UID).collection("botRuns").doc("run_501");
  await assertSucceeds(
    runRef.set({
      userId: ALICE_UID,
      runId: "run_501",
      botId: "bot_101",
      botName: "EMA Crossover Bot",
      mode: "BACKTEST",
      symbol: "XAUUSD",
      timeframe: "5m",
      status: "COMPLETED",
      totalTrades: 14,
      netPnlUsd: 342.5,
      winRatePercent: 64.3,
      maxDrawdownPercent: 3.1,
      summaryNote: "Backtest completed cleanly",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("botRuns").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("botRuns").get());
});

test("bot_signals enforces strict non-secret schema, PENDING create status, status-only update, and owner isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const created = new Date(Date.now() - 4000);
  const updated = new Date(Date.now() - 1000);

  const sigRef = aliceDb.collection("users").doc(ALICE_UID).collection("bot_signals").doc("sig_abc123def456");

  // Valid PENDING signal created by owner
  await assertSucceeds(
    sigRef.set({
      signalId: "sig_abc123def456",
      userId: ALICE_UID,
      strategyName: "HeikinAshiScalper",
      symbol: "XAUUSD",
      side: "BUY",
      candleTimestampMs: 1700000000000,
      suggestedLotSize: 0.01,
      status: "PENDING",
      source: "SIDE_CANDLE_ANDROID",
      createdAtEpochMs: Date.now() - 4000,
      createdAt: created,
    })
  );

  // Owner can list and update execution status only
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("bot_signals").get());
  await assertSucceeds(
    sigRef.update({
      status: "EXECUTED",
      statusReason: "Confirmed on Demo terminal",
      brokerOrderId: "DEMO_987654",
      updatedAt: updated,
    })
  );

  // Mutating side or symbol after creation must fail
  await assertFails(
    sigRef.update({
      side: "SELL",
      updatedAt: updated,
    })
  );

  // Reject creating a signal with any credential/secret field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("bot_signals").doc("sig_bad_secret").set({
      signalId: "sig_bad_secret",
      userId: ALICE_UID,
      strategyName: "Test",
      symbol: "XAUUSD",
      side: "BUY",
      candleTimestampMs: 1700000000000,
      suggestedLotSize: 0.01,
      status: "PENDING",
      source: "SIDE_CANDLE_ANDROID",
      createdAtEpochMs: Date.now() - 2000,
      createdAt: created,
      password: "should_never_be_allowed",
    })
  );

  // Reject creating a pre-executed signal
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("bot_signals").doc("sig_bad_status").set({
      signalId: "sig_bad_status",
      userId: ALICE_UID,
      strategyName: "Test",
      symbol: "XAUUSD",
      side: "BUY",
      candleTimestampMs: 1700000000000,
      suggestedLotSize: 0.01,
      status: "EXECUTED",
      source: "SIDE_CANDLE_ANDROID",
      createdAtEpochMs: Date.now() - 2000,
      createdAt: created,
    })
  );

  // Cross-user and unauthenticated reads/writes are denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("bot_signals").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("bot_signals").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("bot_signals").doc("sig_abc123def456").update({
      status: "CANCELLED",
      updatedAt: updated,
    })
  );

  // Owner can clean up
  await assertSucceeds(sigRef.delete());
});

test("Deleted Exness API collections and worker_leases are denied by global default rule", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const removedCollections = [
    "broker_connections",
    "trading_accounts",
    "bot_status",
    "order_requests",
    "open_positions",
    "trade_history",
    "execution_events",
    "strategy_settings",
    "risk_settings",
    "fcm_tokens",
  ];

  for (const col of removedCollections) {
    await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection(col).get());
    await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection(col).doc("doc_1").set({ x: 1 }));
  }

  await assertFails(aliceDb.collection("worker_leases").doc("primary").get());
  await assertFails(aliceDb.collection("worker_leases").doc("primary").set({ holder: "evil" }));
});
