// Supabase Edge Function "livekit-token": gives a LiveKit call token to signed-in Loomi users
import { createRemoteJWKSet, jwtVerify, SignJWT } from "npm:jose@5.9.6";

const FIREBASE_PROJECT = "echo-loomi-app";
const googleKeys = createRemoteJWKSet(new URL(
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com",
));

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const reply = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", ...CORS_HEADERS },
  });

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }
  // 1. who is calling? check the Firebase login token
  let uid: string;
  try {
    const idToken = (req.headers.get("Authorization") ?? "").replace("Bearer ", "");
    const { payload } = await jwtVerify(idToken, googleKeys, {
      issuer: `https://securetoken.google.com/${FIREBASE_PROJECT}`,
      audience: FIREBASE_PROJECT,
    });
    if (!payload.sub) throw new Error("no user");
    uid = payload.sub;
  } catch {
    return reply({ error: "Not signed in" }, 401);
  }

  // 2. only the two people in the call can join: loomi-call-<uid1>-<uid2>
  const { room } = await req.json().catch(() => ({ room: "" }));
  const prefix = "loomi-call-";
  if (typeof room !== "string" || !room.startsWith(prefix) ||
      !room.slice(prefix.length).split("-").includes(uid.slice(0, 8))) {
    return reply({ error: "Not your call" }, 403);
  }

  // 3. make the LiveKit token
  const url = Deno.env.get("LIVEKIT_URL");
  const key = Deno.env.get("LIVEKIT_API_KEY");
  const secret = Deno.env.get("LIVEKIT_API_SECRET");
  if (!url || !key || !secret) return reply({ error: "LiveKit secrets are missing" }, 500);

  const token = await new SignJWT({
    video: { room, roomJoin: true, canPublish: true, canSubscribe: true },
  })
    .setProtectedHeader({ alg: "HS256", typ: "JWT" })
    .setIssuer(key)
    .setSubject(uid)
    .setNotBefore("0s")
    .setExpirationTime("2h")
    .sign(new TextEncoder().encode(secret));

  return reply({ url, token });
});
