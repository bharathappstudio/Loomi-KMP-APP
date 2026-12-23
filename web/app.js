const starterChats = [
  {
    id: "maya",
    name: "Maya Chen",
    initials: "MC",
    avatar: "avatar-rose",
    online: true,
    time: "now",
    preview: "That sounds like a perfect plan ✨",
    unread: 2,
    messages: [
      { from: "them", text: "Hey! Are we still on for coffee this weekend?", time: "10:32 AM" },
      { from: "you", text: "Absolutely! I found a little place near the park that looks lovely.", time: "10:34 AM" },
      { from: "them", text: "That sounds like a perfect plan ✨", time: "10:36 AM" },
    ],
  },
  {
    id: "leo",
    name: "Leo Martinez",
    initials: "LM",
    avatar: "avatar-blue",
    online: true,
    time: "12m",
    preview: "Sent you the photos from yesterday",
    unread: 0,
    messages: [
      { from: "them", text: "Sent you the photos from yesterday. The sunset came out so good!", time: "9:58 AM" },
      { from: "you", text: "Can't wait to see them 😄", time: "10:02 AM" },
    ],
  },
  {
    id: "amara",
    name: "Amara Okafor",
    initials: "AO",
    avatar: "avatar-gold",
    online: true,
    time: "1h",
    preview: "Voice message · 0:18",
    unread: 0,
    messages: [{ from: "them", text: "Voice message · 0:18", time: "9:14 AM" }],
  },
  {
    id: "noah",
    name: "Noah Williams",
    initials: "NW",
    avatar: "avatar-lilac",
    online: false,
    time: "3h",
    preview: "You: See you there!",
    unread: 0,
    messages: [
      { from: "them", text: "The gallery opens at six. Want to meet there?", time: "Yesterday" },
      { from: "you", text: "See you there!", time: "Yesterday" },
    ],
  },
  {
    id: "sofia",
    name: "Sofia Patel",
    initials: "SP",
    avatar: "avatar-mint",
    online: false,
    time: "1d",
    preview: "Good luck with the launch! 🚀",
    unread: 0,
    messages: [{ from: "them", text: "Good luck with the launch! 🚀", time: "Yesterday" }],
  },
];

const storageKey = "loomi-web-preview-v1";
const appShell = document.querySelector(".app-shell");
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
const chats = loadChats();
let activeChatId = null;

function loadChats() {
  try {
    const saved = JSON.parse(localStorage.getItem(storageKey) || "null");
    if (Array.isArray(saved) && saved.every((chat) => typeof chat.id === "string" && Array.isArray(chat.messages))) {
      return saved;
    }
  } catch {
    // Ignore invalid or unavailable browser storage and start with the preview conversations.
  }
  return starterChats.map((chat) => ({ ...chat, messages: [...chat.messages] }));
}

function saveChats() {
  try {
    localStorage.setItem(storageKey, JSON.stringify(chats));
  } catch {
    // The preview remains usable when browser storage is disabled or full.
  }
}

function createAvatar(initials, className = "") {
  const avatar = document.createElement("span");
  avatar.className = `avatar ${className}`;
  avatar.textContent = initials;
  return avatar;
}

function renderConversations() {
  const query = search.value.trim().toLocaleLowerCase();
  list.replaceChildren();
  const visibleChats = chats.filter((chat) => chat.name.toLocaleLowerCase().includes(query));

  if (visibleChats.length === 0) {
    const empty = document.createElement("p");
    empty.className = "conversation-preview";
    empty.textContent = query ? "No conversations found" : "No conversations yet";
    empty.style.padding = "14px 12px";
    list.append(empty);
    return;
  }

  for (const chat of visibleChats) {
    const button = document.createElement("button");
    button.className = `conversation${chat.id === activeChatId ? " selected" : ""}`;
    button.type = "button";
    button.setAttribute("aria-label", `Open conversation with ${chat.name}`);
    button.setAttribute("aria-current", chat.id === activeChatId ? "true" : "false");
    button.append(createAvatar(chat.initials, chat.avatar));

    const copy = document.createElement("span");
    copy.className = "conversation-copy";
    const title = document.createElement("span");
    title.className = "conversation-title";
    const name = document.createElement("strong");
    name.textContent = chat.name;
    const time = document.createElement("time");
    time.textContent = chat.time;
    title.append(name, time);

    const preview = document.createElement("span");
    preview.className = "conversation-preview";
    preview.textContent = chat.preview;
    copy.append(title, preview);
    button.append(copy);

    if (chat.unread > 0) {
      const badge = document.createElement("span");
      badge.className = "unread-badge";
      badge.textContent = String(chat.unread);
      button.append(badge);
    }
    button.addEventListener("click", () => openChat(chat.id));
    list.append(button);
  }
}

function renderMessages(chat) {
  thread.replaceChildren();
  const divider = document.createElement("div");
  divider.className = "day-divider";
  divider.textContent = "TODAY";
  thread.append(divider);

  for (const message of chat.messages) {
    const row = document.createElement("div");
    row.className = `message-row${message.from === "you" ? " mine" : ""}`;
    if (message.from !== "you") row.append(createAvatar(chat.initials, `${chat.avatar} message-avatar`));

    const bubble = document.createElement("div");
    bubble.className = "message-bubble";
    bubble.textContent = message.text;
    const time = document.createElement("time");
    time.className = "message-time";
    time.textContent = message.time;
    bubble.append(time);
    row.append(bubble);
    thread.append(row);
  }
}

function openChat(chatId) {
  const chat = chats.find((item) => item.id === chatId);
  if (!chat) return;
  activeChatId = chatId;
  chat.unread = 0;
  emptyState.hidden = true;
  thread.hidden = false;
  chatName.textContent = chat.name;
  chatPresence.textContent = chat.online ? "Online now" : "Last seen recently";
  headerAvatar.className = `avatar header-avatar ${chat.avatar}`;
  headerAvatar.textContent = chat.initials;
  messageInput.disabled = false;
  sendButton.disabled = false;
  messageInput.placeholder = `Write a message to ${chat.name}`;
  appShell.classList.add("chat-open");
  renderConversations();
  renderMessages(chat);
  saveChats();
  messageArea.scrollTop = messageArea.scrollHeight;
  messageInput.focus();
}

function sendMessage(event) {
  event.preventDefault();
  const text = messageInput.value.trim();
  const chat = chats.find((item) => item.id === activeChatId);
  if (!chat || !text || text.length > 10000) return;

  const now = new Date();
  chat.messages.push({
    from: "you",
    text,
    time: now.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" }),
  });
  chat.preview = `You: ${text}`;
  chat.time = "now";
  messageInput.value = "";
  saveChats();
  renderConversations();
  renderMessages(chat);
  messageArea.scrollTop = messageArea.scrollHeight;
  messageInput.focus();
}

search.addEventListener("input", renderConversations);
composer.addEventListener("submit", sendMessage);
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
  search.placeholder = "Find someone to message";
});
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
renderConversations();
