const legacyKey = new TextEncoder().encode("loomi_secret_key");

export function encryptMessage(text) {
  const bytes = new TextEncoder().encode(text);
  const encrypted = new Uint8Array(bytes.length);
  for (let index = 0; index < bytes.length; index += 1) {
    encrypted[index] = bytes[index] ^ legacyKey[index % legacyKey.length];
  }
  return `e2e:${btoa(String.fromCharCode(...encrypted))}`;
}

export function decryptMessage(value) {
  if (typeof value !== "string" || !value.startsWith("e2e:")) return value || "";
  try {
    const binary = atob(value.slice(4).replace(/\s/g, ""));
    const encrypted = Uint8Array.from(binary, (character) => character.charCodeAt(0));
    const bytes = new Uint8Array(encrypted.length);
    for (let index = 0; index < encrypted.length; index += 1) {
      bytes[index] = encrypted[index] ^ legacyKey[index % legacyKey.length];
    }
    return new TextDecoder().decode(bytes);
  } catch {
    return value;
  }
}
