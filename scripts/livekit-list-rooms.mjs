import { createHmac } from "node:crypto";

const required = ["LIVEKIT_URL", "LIVEKIT_API_KEY", "LIVEKIT_API_SECRET"];
const missing = required.filter((name) => !process.env[name]);

if (missing.length) {
  console.error(`Missing required environment variables: ${missing.join(", ")}`);
  process.exit(1);
}

const { LIVEKIT_URL, LIVEKIT_API_KEY, LIVEKIT_API_SECRET } = process.env;
const livekitUrl = new URL(LIVEKIT_URL);

if (livekitUrl.protocol === "wss:") {
  livekitUrl.protocol = "https:";
} else if (livekitUrl.protocol === "ws:") {
  livekitUrl.protocol = "http:";
} else if (livekitUrl.protocol !== "https:" && livekitUrl.protocol !== "http:") {
  console.error("LIVEKIT_URL must use ws, wss, http, or https.");
  process.exit(1);
}

const base64url = (value) => Buffer.from(value).toString("base64url");
const now = Math.floor(Date.now() / 1000);
const header = base64url(JSON.stringify({ alg: "HS256", typ: "JWT" }));
const payload = base64url(JSON.stringify({
  iss: LIVEKIT_API_KEY,
  nbf: now,
  exp: now + 60,
  video: { roomList: true },
}));
const unsignedToken = `${header}.${payload}`;
const signature = createHmac("sha256", LIVEKIT_API_SECRET)
  .update(unsignedToken)
  .digest("base64url");
const token = `${unsignedToken}.${signature}`;

livekitUrl.pathname = `${livekitUrl.pathname.replace(/\/$/, "")}/twirp/livekit.RoomService/ListRooms`;

try {
  const response = await fetch(livekitUrl, {
    method: "POST",
    redirect: "error",
    signal: AbortSignal.timeout(15_000),
    headers: {
      Authorization: `Bearer ${token}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({}),
  });

  if (!response.ok) {
    console.error(`LiveKit ListRooms failed with HTTP ${response.status}.`);
    process.exitCode = 1;
  } else {
    const result = await response.json();
    console.log(`LiveKit ListRooms succeeded; ${Array.isArray(result.rooms) ? result.rooms.length : 0} room(s) returned.`);
  }
} catch (error) {
  console.error(`LiveKit ListRooms request failed: ${error.name}.`);
  process.exitCode = 1;
}
