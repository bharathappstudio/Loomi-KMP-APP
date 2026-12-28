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
    if (!msg || !msg.senderId || !msg.receiverId) return;

    const snap = await getDatabase().ref(`users/${msg.receiverId}/fcmToken`).get();
    const token = snap.val();
    if (!token) {
      logger.warn("No fcmToken for receiver", msg.receiverId);
      return;
    }

    const senderProfile = await getDatabase().ref(`users/${msg.senderId}`).get().catch((error) => {
      logger.warn("Could not load sender profile for push", msg.senderId, error);
      return null;
    });
    const profileName = senderProfile?.child("name").val();
    const senderName = typeof profileName === "string" && profileName ? profileName : "New Message";

    // FCM data is limited to 4 KB, so long messages and photos are not sent
    const text = typeof msg.message === "string" && msg.message.length <= 3000 ? msg.message : "";

    await getMessaging().send({
      token,
      // Android displays this automatically when the app is backgrounded or closed.
      // Keep the body generic: message text may be encrypted in the database.
      notification: { title: "Loomi", body: "You have a new message" },
      data: { type: "message", senderId: msg.senderId, senderName, chatId: event.params.chatId, text },
      android: {
        priority: "high",
        notification: { channelId: "loomi_messages" },
      },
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

    const room = String(request.data?.room || "");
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
