const { onValueCreated } = require("firebase-functions/v2/database");
const logger = require("firebase-functions/logger");
const { initializeApp } = require("firebase-admin/app");
const { getDatabase } = require("firebase-admin/database");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

// Runs for every new chat message and pushes it to the receiver's phone.
exports.notifyMessage = onValueCreated(
  { ref: "/chats/{chatId}/{msgId}", instance: "echo-loomi-app-default-rtdb", region: "us-central1" },
  async (event) => {
    const msg = event.data.val();
    if (
      !msg
      || typeof msg.senderId !== "string"
      || typeof msg.receiverId !== "string"
      || !msg.senderId
      || !msg.receiverId
    ) return;

    const snap = await getDatabase().ref(`users/${msg.receiverId}/fcmToken`).get();
    const token = snap.val();
    if (typeof token !== "string" || !token) {
      logger.warn("No fcmToken for receiver", msg.receiverId);
      return;
    }

    // FCM data is limited to 4 KB, so long messages and photos are not sent
    const text = typeof msg.message === "string" && Buffer.byteLength(msg.message, "utf8") <= 3000
      ? msg.message
      : "";

    await getMessaging().send({
      token,
      data: { type: "message", senderId: msg.senderId, chatId: event.params.chatId, text },
      android: { priority: "high" },
    });
    logger.info("Push sent to", msg.receiverId);
  }
);

// ---------- LiveKit call token ----------
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const { AccessToken } = require("livekit-server-sdk");

const LIVEKIT_URL = defineSecret("LIVEKIT_URL");
const LIVEKIT_API_KEY = defineSecret("LIVEKIT_API_KEY");
const LIVEKIT_API_SECRET = defineSecret("LIVEKIT_API_SECRET");

// Gives a logged-in user a short-lived token, only for a room that is their own call.
exports.livekitToken = onCall(
  { region: "us-central1", secrets: [LIVEKIT_URL, LIVEKIT_API_KEY, LIVEKIT_API_SECRET] },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) throw new HttpsError("unauthenticated", "Log in first");

    const room = request.data?.room;
    if (typeof room !== "string") {
      throw new HttpsError("permission-denied", "Not your call");
    }

    const match = room.match(/^loomi-call-([A-Za-z0-9]{8})-([A-Za-z0-9]{8})$/);
    if (!match || !match.slice(1).includes(uid.slice(0, 8))) {
      throw new HttpsError("permission-denied", "Not your call");
    }

    const token = new AccessToken(LIVEKIT_API_KEY.value(), LIVEKIT_API_SECRET.value(), {
      identity: uid,
      ttl: "10m",
    });
    token.addGrant({ roomJoin: true, room });

    return { url: LIVEKIT_URL.value(), token: await token.toJwt() };
  }
);
