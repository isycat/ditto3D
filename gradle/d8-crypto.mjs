// The d8 shell has no Web Crypto, which every browser has and Kotlin's Uuid.random() needs. Good enough for ids in tests.
globalThis.crypto ??= {getRandomValues: array => array.map((_, i) => array[i] = Math.random() * 256)};
