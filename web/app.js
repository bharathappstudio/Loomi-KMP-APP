import { decryptMessage, encryptMessage } from "./message-format.js";

const firebaseVersion = "13.5.1";
const firebaseSdkBase = `https://www.gstatic.com/firebasejs/${firebaseVersion}`;
const authScreen = document.querySelector("#auth-screen");
const authMessage = document.querySelector("#auth-message");
const googleLogin = document.querySelector("#google-login");
const googleLoginLabel = document.querySelector("#google-login-label");
const appShell = document.querySelector("#app-shell");
const list = document.querySelector("#conversation-list");
const search = document.querySelector("#search");
const emptyState = document.querySelector("#empty-state");
const thread = document.querySelector("#message-thread");
const chatName = document.querySelector("#chat-name");
const chatPresence = document.querySelector("#chat-presence");
const headerAvatar = document.querySelector("#header-avatar");
const messageArea = document.querySelector("#message-area");
const composer = document.querySelector("#composer");
const messageInput = document.querySelector("#message-input");
const sendButton = document.querySelector("#send-button");
const photoButton = document.querySelector("#photo-button");
const photoInput = document.querySelector("#photo-input");
const connectionNotice = document.querySelector("#connection-notice");
const connectionTitle = document.querySelector("#connection-title");
const connectionCopy = document.querySelector("#connection-copy");

let authSdk;
let databaseSdk;
let auth;
let database;
let currentUser = null;
let contacts = [];
let messages = [];
let activeContact = null;
let usersUnsubscribe;
let chatUnsubscribe;
let presenceUnsubscribe;
let previewUnsubscribers = new Map();
let latestMessages = new Map();
let authGeneration = 0;
let sending = false;

function setAuthStatus(message, isError = false) {
  authMessage.textContent = message;
  authMessage.classList.toggle("is-error", isError);
}

function setConnectionStatus(title, message, isError = false) {
  connectionTitle.textContent = title;
  connectionCopy.textContent = message;
  connectionNotice.classList.toggle("is-error", isError);
}

function readableError(error) {
  switch (error?.code) {
    case "auth/unauthorized-domain":
      return `Google sign-in is blocked for ${window.location.hostname}. Add this host to Firebase Authentication's Authorized domains.`;
    case "auth/operation-not-allowed":
      return "Google sign-in is not enabled for this Firebase project.";
    case "auth/popup-blocked":
      return "Your browser blocked the Google sign-in window. Allow pop-ups and try again.";
    case "database/permission-denied":
      return "Firebase denied access. Check the Realtime Database rules for this signed-in account.";
    default:
      return error?.message || "The request failed. Check your connection and try again.";
  }
}

async function loadFirebaseConfig() {
  const configUrls = [
    new URL("./google-services.json", import.meta.url),
    new URL("../app/google-services.json", import.meta.url),
  ];
  let lastError;

  for (const url of configUrls) {
    try {
      const response = await fetch(url, { cache: "no-store" });
      if (!response.ok) {
        lastError = new Error(`Firebase client settings returned HTTP ${response.status}.`);
        continue;
      }

      const source = await response.json();
      const project = source.project_info;
      const client = source.client?.find(
        (entry) => entry.client_info?.android_client_info?.package_name === "com.echo.loomi",
      ) ?? source.client?.[0];
      const apiKey = client?.api_key?.[0]?.current_key;
      const projectId = project?.project_id;

      if (!apiKey || !projectId || !project.project_number) {
        throw new Error("The Loomi Firebase client settings are incomplete.");
      }

      return {
        apiKey,
        authDomain: `${projectId}.firebaseapp.com`,
        databaseURL: `https://${projectId}-default-rtdb.firebaseio.com`,
        projectId,
        storageBucket: project.storage_bucket,
        messagingSenderId: String(project.project_number),
      };
    } catch (error) {
      lastError = error;
    }
  }

  throw new Error(
    "Could not load Firebase settings. Open the deployed app from GitHub Pages or serve the repository root locally.",
    { cause: lastError },
  );
}

function initials(name) {
  return String(name || "Loomi")
    .trim()
    .split(/\s+/)
    .slice(0, 2)
    .map((part) => part[0] || "")
    .join("")
    .toUpperCase();
}

function colorFor(uid) {
  const colors = ["avatar-rose", "avatar-blue", "avatar-gold", "avatar-lilac", "avatar-mint"];
  let hash = 0;
  for (const character of uid) hash = (hash * 31 + character.charCodeAt(0)) >>> 0;
  return colors[hash % colors.length];
}

function safeImageSource(value) {
  if (typeof value !== "string") return null;
  if (/^https:\/\//i.test(value)) return value;
  if (/^data:image\/(?:jpeg|png|webp);base64,/i.test(value)) return value;
  return null;
}

function createAvatar(name, uid, imageName, className = "") {
  const avatar = document.createElement("span");
  avatar.className = `avatar ${colorFor(uid)} ${className}`.trim();
  avatar.setAttribute("aria-hidden", "true");

  const imageSource = safeImageSource(imageName);
  if (imageSource) {
    const image = document.createElement("img");
    image.alt = "";
    image.referrerPolicy = "no-referrer";
    image.src = imageSource;
    image.addEventListener("error", () => image.remove(), { once: true });
    avatar.append(image);
  } else {
    avatar.textContent = initials(name);
  }
  return avatar;
}

function isOnline(user) {
  const lastSeen = Number(user.lastSeen) || 0;
  return String(user.status).toLowerCase() === "online" && Date.now() - lastSeen < 60_000;
}

function formatRelativeTime(timestamp) {
  const value = Number(timestamp);
  if (!value) return "";
  const difference = Math.max(0, Date.now() - value);
  const minutes = Math.floor(difference / 60_000);
  if (minutes < 1) return "now";
  if (minutes < 60) return `${minutes}m`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours}h`;
  return `${Math.floor(hours / 24)}d`;
}

function conversationPreview(user) {
  const latest = latestMessages.get(user.uid);
  if (!latest) return isOnline(user) ? "Online" : "Offline";
  const text = decryptMessage(latest.message);
  return text.startsWith("img:") ? "Sent a photo" : text;
}

function renderProfile(user) {
  const name = user.displayName || user.email || "Loomi user";
  const avatar = document.querySelector("#current-avatar");
  const imageSource = safeImageSource(user.photoURL);
  avatar.replaceChildren();
  if (imageSource) {
    const image = document.createElement("img");
    image.alt = "";
    image.referrerPolicy = "no-referrer";
    image.src = imageSource;
    image.addEventListener("error", () => {
      avatar.textContent = initials(name);
    }, { once: true });
    avatar.append(image);
  } else {
    avatar.textContent = initials(name);
  }
  document.querySelector("#current-name").textContent = name;
  document.querySelector("#current-email").textContent = user.email || "Google account";
}

function updateHeaderAvatar(user) {
  const updated = createAvatar(user.name, user.uid, user.imageName, "header-avatar");
  headerAvatar.className = updated.className;
  headerAvatar.replaceChildren(...updated.childNodes);
}

function renderConversations() {
  const query = search.value.trim().toLocaleLowerCase();
  const visibleContacts = contacts
    .filter((user) => user.name.toLocaleLowerCase().includes(query))
    .sort((left, right) => {
      const onlineDifference = Number(isOnline(right)) - Number(isOnline(left));
      const leftTime = Number(latestMessages.get(left.uid)?.timestamp) || 0;
      const rightTime = Number(latestMessages.get(right.uid)?.timestamp) || 0;
      return onlineDifference || rightTime - leftTime;
    });

  document.querySelector("#online-count").textContent = `${contacts.filter(isOnline).length} online`;
  list.replaceChildren();

  if (visibleContacts.length === 0) {
    const empty = document.createElement("p");
    empty.className = "conversation-preview";
    empty.textContent = query ? "No Loomi users match this search." : "No other Loomi accounts found.";
    empty.style.padding = "14px 12px";
    list.append(empty);
    return;
  }

  for (const user of visibleContacts) {
    const button = document.createElement("button");
    button.className = `conversation${user.uid === activeContact?.uid ? " selected" : ""}`;
    button.type = "button";
    button.setAttribute("aria-label", `Open conversation with ${user.name}`);
    button.setAttribute("aria-current", user.uid === activeContact?.uid ? "true" : "false");
    button.append(createAvatar(user.name, user.uid, user.imageName));

    if (isOnline(user)) {
      const presenceDot = document.createElement("span");
      presenceDot.className = "presence-dot";
      presenceDot.setAttribute("aria-label", "Online");
      button.firstElementChild.append(presenceDot);
    }

    const copy = document.createElement("span");
    copy.className = "conversation-copy";
    const title = document.createElement("span");
    title.className = "conversation-title";
    const name = document.createElement("strong");
    name.textContent = user.name;
    const time = document.createElement("time");
    time.textContent = formatRelativeTime(user.lastMessageTime);
    title.append(name, time);

    const preview = document.createElement("span");
    preview.className = "conversation-preview";
    preview.textContent = conversationPreview(user);
    copy.append(title, preview);
    button.append(copy);
    button.addEventListener("click", () => openChat(user.uid));
    list.append(button);
  }
}

function formatDay(timestamp) {
  const date = new Date(Number(timestamp) || Date.now());
  const today = new Date();
  const yesterday = new Date();
  yesterday.setDate(today.getDate() - 1);
  if (date.toDateString() === today.toDateString()) return "TODAY";
  if (date.toDateString() === yesterday.toDateString()) return "YESTERDAY";
  return date.toLocaleDateString([], { month: "short", day: "numeric", year: "numeric" }).toUpperCase();
}

function formatMessageTime(timestamp) {
  return new Date(Number(timestamp) || Date.now()).toLocaleTimeString([], {
    hour: "numeric",
    minute: "2-digit",
  });
}

function appendMessageImage(container, payload) {
  const base64 = payload.slice(4).replace(/\s/g, "");
  if (!base64 || !/^[A-Za-z0-9+/=]+$/.test(base64)) {
    container.textContent = "This photo cannot be displayed.";
    return;
  }
  const image = document.createElement("img");
  image.className = "message-photo";
  image.alt = "Shared photo";
  image.loading = "lazy";
  image.src = `data:image/jpeg;base64,${base64}`;
  image.addEventListener("error", () => {
    image.remove();
    container.textContent = "This photo cannot be displayed.";
  }, { once: true });
  container.append(image);
}

function renderMessages() {
  thread.replaceChildren();
  emptyState.hidden = true;
  thread.hidden = false;

  if (messages.length === 0) {
    const empty = document.createElement("p");
    empty.className = "conversation-preview";
    empty.textContent = "No messages yet. Send the first one.";
    thread.append(empty);
    return;
  }

  let previousDay = "";
  for (const message of messages) {
    const day = formatDay(message.timestamp);
    if (day !== previousDay) {
      const divider = document.createElement("div");
      divider.className = "day-divider";
      divider.textContent = day;
      thread.append(divider);
      previousDay = day;
    }

    const isMine = message.senderId === currentUser?.uid;
    const row = document.createElement("div");
    row.className = `message-row${isMine ? " mine" : ""}`;
    if (!isMine && activeContact) {
      row.append(createAvatar(activeContact.name, activeContact.uid, activeContact.imageName, "message-avatar"));
    }

    const bubble = document.createElement("div");
    bubble.className = "message-bubble";
    const body = decryptMessage(message.message || "");
    if (body.startsWith("img:")) appendMessageImage(bubble, body);
    else bubble.append(document.createTextNode(body));

    const time = document.createElement("time");
    time.className = "message-time";
    time.textContent = formatMessageTime(message.timestamp);
    bubble.append(time);
    row.append(bubble);
    thread.append(row);
  }
  messageArea.scrollTop = messageArea.scrollHeight;
}

function chatIdFor(firstUid, secondUid) {
  return firstUid < secondUid ? `${firstUid}_${secondUid}` : `${secondUid}_${firstUid}`;
}

function openChat(uid) {
  const contact = contacts.find((user) => user.uid === uid);
  if (!contact || !currentUser || !database) return;

  activeContact = contact;
  messages = [];
  emptyState.hidden = true;
  thread.hidden = false;
  chatName.textContent = contact.name;
  chatPresence.textContent = isOnline(contact) ? "Online now" : "Last seen recently";
  updateHeaderAvatar(contact);
  messageInput.disabled = false;
  messageInput.placeholder = `Write a message to ${contact.name}`;
  photoButton.disabled = false;
  appShell.classList.add("chat-open");
  renderConversations();
  renderMessages();
  messageInput.focus();

  chatUnsubscribe?.();
  const path = `chats/${chatIdFor(currentUser.uid, contact.uid)}`;
  chatUnsubscribe = databaseSdk.onValue(
    databaseSdk.ref(database, path),
    (snapshot) => {
      const value = snapshot.val() || {};
      messages = Object.values(value)
        .filter((message) => message && typeof message.message === "string")
        .sort((left, right) => (Number(left.timestamp) || 0) - (Number(right.timestamp) || 0));
      renderMessages();
    },
    (error) => {
      console.error("Loomi chat listener failed.", error);
      setConnectionStatus("Chat sync unavailable", readableError(error), true);
    },
  );
}

function normalizeContacts(snapshot, uid) {
  const value = snapshot.val() || {};
  return Object.entries(value)
    .filter(([userId, record]) => userId !== uid && record && typeof record === "object")
    .map(([userId, record]) => ({
      uid: userId,
      name: String(record.name || record.email || "Loomi user"),
      email: String(record.email || ""),
      status: String(record.status || "Offline"),
      lastSeen: Number(record.lastSeen) || 0,
      imageName: String(record.imageName || ""),
    }));
}

function stopLiveSubscriptions() {
  usersUnsubscribe?.();
  chatUnsubscribe?.();
  presenceUnsubscribe?.();
  for (const unsubscribe of previewUnsubscribers.values()) unsubscribe();
  previewUnsubscribers.clear();
  latestMessages.clear();
  usersUnsubscribe = undefined;
  chatUnsubscribe = undefined;
  presenceUnsubscribe = undefined;
}

function subscribeToChatPreviews(uid) {
  const contactIds = new Set(contacts.map((user) => user.uid));
  for (const [contactUid, unsubscribe] of previewUnsubscribers) {
    if (contactIds.has(contactUid)) continue;
    unsubscribe();
    previewUnsubscribers.delete(contactUid);
    latestMessages.delete(contactUid);
  }

  for (const contact of contacts) {
    if (previewUnsubscribers.has(contact.uid)) continue;
    const chatId = chatIdFor(uid, contact.uid);
    const lastMessages = databaseSdk.query(
      databaseSdk.ref(database, `chats/${chatId}`),
      databaseSdk.orderByKey(),
      databaseSdk.limitToLast(2),
    );
    const unsubscribe = databaseSdk.onValue(
      lastMessages,
      (snapshot) => {
        if (currentUser?.uid !== uid) return;
        const latest = Object.values(snapshot.val() || {})
          .filter((message) => message && typeof message.message === "string")
          .sort((left, right) => (Number(left.timestamp) || 0) - (Number(right.timestamp) || 0))
          .at(-1);
        if (latest) latestMessages.set(contact.uid, latest);
        else latestMessages.delete(contact.uid);
        renderConversations();
      },
      (error) => {
        console.error("Loomi conversation preview listener failed.", error);
        setConnectionStatus("Chat previews unavailable", readableError(error), true);
      },
    );
    previewUnsubscribers.set(contact.uid, unsubscribe);
  }
}

function subscribeToContacts(uid) {
  usersUnsubscribe?.();
  usersUnsubscribe = databaseSdk.onValue(
    databaseSdk.ref(database, "users"),
    (snapshot) => {
      contacts = normalizeContacts(snapshot, uid);
      subscribeToChatPreviews(uid);
      if (activeContact) {
        activeContact = contacts.find((user) => user.uid === activeContact.uid) || activeContact;
        chatName.textContent = activeContact.name;
        chatPresence.textContent = isOnline(activeContact) ? "Online now" : "Last seen recently";
        updateHeaderAvatar(activeContact);
      }
      renderConversations();
    },
    (error) => {
      console.error("Loomi user listener failed.", error);
      setConnectionStatus("Contacts unavailable", readableError(error), true);
    },
  );
}

function connectPresence(uid) {
  presenceUnsubscribe?.();
  const connected = databaseSdk.ref(database, ".info/connected");
  presenceUnsubscribe = databaseSdk.onValue(connected, (snapshot) => {
    if (snapshot.val() !== true || currentUser?.uid !== uid) return;

    const statusRef = databaseSdk.ref(database, `users/${uid}/status`);
    const lastSeenRef = databaseSdk.ref(database, `users/${uid}/lastSeen`);
    void (async () => {
      await databaseSdk.onDisconnect(statusRef).set("Offline");
      await databaseSdk.onDisconnect(lastSeenRef).set(databaseSdk.serverTimestamp());
      await databaseSdk.update(databaseSdk.ref(database, `users/${uid}`), {
        status: "Online",
        lastSeen: databaseSdk.serverTimestamp(),
      });
    })().catch((error) => {
      console.error("Loomi presence update failed.", error);
      setConnectionStatus("Presence unavailable", readableError(error), true);
    });
  }, (error) => {
    console.error("Loomi connection listener failed.", error);
    setConnectionStatus("Connection status unavailable", readableError(error), true);
  });
}

async function enterSession(user, generation) {
  currentUser = user;
  contacts = [];
  activeContact = null;
  messages = [];
  appShell.hidden = false;
  authScreen.hidden = true;
  appShell.classList.remove("chat-open");
  renderProfile(user);
  renderConversations();
  chatName.textContent = "Choose a conversation";
  chatPresence.textContent = "Live Loomi conversations";
  emptyState.hidden = false;
  thread.hidden = true;
  messageInput.disabled = true;
  messageInput.placeholder = "Select a conversation to start chatting";
  sendButton.disabled = true;
  photoButton.disabled = true;
  setConnectionStatus("Connecting to Loomi", "Loading your account and contacts…");

  try {
    const userRef = databaseSdk.ref(database, `users/${user.uid}`);
    const profileSnapshot = await databaseSdk.get(userRef);
    if (generation !== authGeneration) return;
    const profile = profileSnapshot.val() || {};
    renderProfile({ ...user, photoURL: profile.imageName || user.photoURL });
    const updates = {
      uid: user.uid,
      name: user.displayName || user.email || "Loomi user",
      email: user.email || "",
      status: "Online",
      loginType: profile.loginType || "google",
      lastSeen: databaseSdk.serverTimestamp(),
    };
    if (!profile.imageName && user.photoURL) updates.imageName = user.photoURL;
    await databaseSdk.update(userRef, updates);
    if (generation !== authGeneration) return;

    subscribeToContacts(user.uid);
    connectPresence(user.uid);
    setConnectionStatus("Connected to Loomi", "Your account data and conversations sync with Android and Desktop.");
  } catch (error) {
    console.error("Loomi account data could not be loaded.", error);
    setConnectionStatus("Loomi data unavailable", readableError(error), true);
  }
}

function handleAuthState(user) {
  const generation = ++authGeneration;
  stopLiveSubscriptions();
  currentUser = null;
  activeContact = null;
  contacts = [];
  messages = [];

  if (!user) {
    appShell.hidden = true;
    authScreen.hidden = false;
    googleLogin.disabled = false;
    googleLoginLabel.textContent = "Continue with Google";
    setAuthStatus("Sign in to load your Loomi account.");
    renderConversations();
    return;
  }

  void enterSession(user, generation);
}

async function sendPayload(payload, clearComposerText = false) {
  if (!currentUser || !activeContact || sending) return;
  if (payload.length > 10_000_000) {
    setConnectionStatus("Message too large", "Choose a smaller photo or send a shorter message.", true);
    return;
  }

  const uid = currentUser.uid;
  const recipientUid = activeContact.uid;
  const chatId = chatIdFor(uid, recipientUid);
  const messageRef = databaseSdk.push(databaseSdk.ref(database, `chats/${chatId}`));
  if (!messageRef.key) {
    setConnectionStatus("Message not sent", "Firebase could not create a message ID. Try again.", true);
    return;
  }

  const timestamp = Date.now();
  const message = {
    id: messageRef.key,
    senderId: uid,
    receiverId: recipientUid,
    message: payload,
    timestamp,
    idempotencyKey: messageRef.key,
  };
  sending = true;
  const composerText = messageInput.value;
  messageInput.disabled = true;
  sendButton.disabled = true;
  photoButton.disabled = true;

  try {
    await databaseSdk.set(messageRef, message);
    if (clearComposerText && messageInput.value === composerText) messageInput.value = "";
    setConnectionStatus("Connected to Loomi", "Message sent to your live conversation.");
  } catch (error) {
    console.error("Loomi message could not be sent.", error);
    setConnectionStatus("Message not sent", readableError(error), true);
  } finally {
    sending = false;
    messageInput.disabled = !activeContact;
    sendButton.disabled = !activeContact;
    photoButton.disabled = !activeContact;
  }
}

function handleSendText(event) {
  event.preventDefault();
  const text = messageInput.value.trim();
  if (!text || text.length > 10_000) return;
  const encrypted = encryptMessage(text);
  void sendPayload(encrypted, true);
}

async function compressPhoto(file) {
  if (!file.type.startsWith("image/")) throw new Error("Choose an image file.");
  if (file.size > 20 * 1024 * 1024) throw new Error("Choose an image smaller than 20 MB.");
  if (typeof createImageBitmap !== "function") throw new Error("This browser cannot resize photos.");

  const bitmap = await createImageBitmap(file);
  const scale = Math.min(1, 2000 / Math.max(bitmap.width, bitmap.height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(bitmap.width * scale));
  canvas.height = Math.max(1, Math.round(bitmap.height * scale));
  const context = canvas.getContext("2d");
  if (!context) throw new Error("This browser could not prepare the photo.");
  context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  bitmap.close();

  const blob = await new Promise((resolve, reject) => {
    canvas.toBlob((result) => {
      if (result) resolve(result);
      else reject(new Error("This browser could not encode the photo."));
    }, "image/jpeg", 0.9);
  });
  const dataUrl = await new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result);
    reader.onerror = () => reject(new Error("The photo could not be read."));
    reader.readAsDataURL(blob);
  });
  return String(dataUrl).slice(String(dataUrl).indexOf(",") + 1);
}

async function handlePhotoSelection() {
  const file = photoInput.files?.[0];
  photoInput.value = "";
  if (!file) return;
  try {
    setConnectionStatus("Preparing photo", "Resizing the image for Loomi…");
    const base64 = await compressPhoto(file);
    await sendPayload(`img:${base64}`);
  } catch (error) {
    console.error("Loomi photo could not be sent.", error);
    setConnectionStatus("Photo not sent", readableError(error), true);
  }
}

async function signIn() {
  if (!auth || !authSdk) return;
  googleLogin.disabled = true;
  googleLoginLabel.textContent = "Opening Google…";
  setAuthStatus("Waiting for Google sign-in…");
  const provider = new authSdk.GoogleAuthProvider();
  provider.setCustomParameters({ prompt: "select_account" });
  try {
    await authSdk.signInWithPopup(auth, provider);
  } catch (error) {
    console.error("Loomi Google sign-in failed.", error);
    googleLogin.disabled = false;
    googleLoginLabel.textContent = "Continue with Google";
    setAuthStatus(readableError(error), true);
  }
}

async function signOut() {
  if (!auth || !currentUser) return;
  const uid = currentUser.uid;
  const button = document.querySelector("#sign-out");
  button.disabled = true;
  try {
    await databaseSdk.update(databaseSdk.ref(database, `users/${uid}`), {
      status: "Offline",
      lastSeen: databaseSdk.serverTimestamp(),
    });
  } catch (error) {
    console.error("Could not update Loomi presence before sign-out.", error);
    setConnectionStatus("Presence update failed", readableError(error), true);
  }
  try {
    await authSdk.signOut(auth);
  } catch (error) {
    console.error("Loomi sign-out failed.", error);
    setConnectionStatus("Sign-out failed", readableError(error), true);
    button.disabled = false;
  }
}

async function initializeLoomi() {
  try {
    const firebaseConfig = await loadFirebaseConfig();
    const [appModule, authModule, databaseModule] = await Promise.all([
      import(`${firebaseSdkBase}/firebase-app.js`),
      import(`${firebaseSdkBase}/firebase-auth.js`),
      import(`${firebaseSdkBase}/firebase-database.js`),
    ]);
    authSdk = authModule;
    databaseSdk = databaseModule;
    const firebaseApp = appModule.initializeApp(firebaseConfig);
    auth = authSdk.getAuth(firebaseApp);
    database = databaseSdk.getDatabase(firebaseApp);
    googleLogin.disabled = false;
    googleLoginLabel.textContent = "Continue with Google";
    setAuthStatus("Sign in to load your Loomi account.");
    authSdk.onAuthStateChanged(auth, handleAuthState, (error) => {
      console.error("Loomi authentication state could not be read.", error);
      setAuthStatus(readableError(error), true);
    });
  } catch (error) {
    console.error("Loomi web authentication could not initialize.", error);
    googleLogin.disabled = true;
    googleLoginLabel.textContent = "Sign-in unavailable";
    setAuthStatus(readableError(error), true);
  }
}

search.addEventListener("input", renderConversations);
composer.addEventListener("submit", handleSendText);
document.querySelector("#back-button").addEventListener("click", () => appShell.classList.remove("chat-open"));
document.querySelector("#theme-toggle").addEventListener("click", () => {
  document.body.classList.toggle("dark");
  try {
    localStorage.setItem("loomi-web-theme", document.body.classList.contains("dark") ? "dark" : "light");
  } catch {
    // Theme changes still apply for this page when browser storage is unavailable.
  }
});
document.querySelector("#new-chat").addEventListener("click", () => {
  search.focus();
  search.placeholder = "Find a Loomi user";
});
document.querySelector("#sign-out").addEventListener("click", () => void signOut());
googleLogin.addEventListener("click", () => void signIn());
photoButton.addEventListener("click", () => photoInput.click());
photoInput.addEventListener("change", () => void handlePhotoSelection());
document.addEventListener("keydown", (event) => {
  if (event.key === "/" && document.activeElement !== search && document.activeElement !== messageInput) {
    event.preventDefault();
    search.focus();
  }
  if (event.key === "Escape" && window.matchMedia("(max-width: 760px)").matches) {
    appShell.classList.remove("chat-open");
  }
});

try {
  if (localStorage.getItem("loomi-web-theme") === "dark") document.body.classList.add("dark");
} catch {
  // Theme preference is optional in private browsing.
}

initializeLoomi();
