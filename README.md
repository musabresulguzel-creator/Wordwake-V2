# WordWake 5.0 — Android vocabulary app

WordWake is a native Android Kotlin project with an offline vocabulary deck and an optional online vocabulary expansion service.

## Offline vocabulary pack

- Exactly **2,000 unique headwords** are available under each of A1, A2, B1, B2, and C1 (10,000 total across those five level filters).
- The existing curated starter words are kept. The additional offline records are bundled in `app/src/main/assets/vocab.json`; starter-word IPA data is in `starter_pronunciations.json`.
- Every bundled record has the written English headword, an IPA pronunciation, and an offline example sentence. The fallback example is a simple learning-context sentence; when the online dictionary returns a contextual example, WordWake replaces it and caches the result.
- A small number of original starter words are kept under the unclassified `Diğer` label and are outside the five 2,000-word level counts.

### CEFR-label limitation

The five 2,000-word groups are **approximate study bands**, not an official or independently verified CEFR wordlist. The additional words are grouped using frequency ranking, with the starter entries retaining their original labels. Frequency is not the same thing as CEFR difficulty, so a few words may be easier or harder than their displayed band suggests. The app shows this note in its progress area.

### Meaning limitation

The original curated starter words keep their Turkish meanings. For the expanded offline pack, the Turkish meaning is downloaded on first successful internet lookup using the English dictionary and translation services, then cached on the device. Once cached, it remains available offline. Therefore, the first use of an uncached expanded word without internet may show that its Turkish meaning has not been downloaded yet.

## Online expansion

When a connection is available, WordWake:

1. Discovers additional candidates from general vocabulary topics using Datamuse.
2. Checks candidate entries with Free Dictionary API.
3. Requests a Turkish gloss from MyMemory.
4. Saves successful additions locally, so they remain in the deck when the phone is offline.

A successful refresh can add up to 25 words. The service runs separately from card-detail lookups so the current card can still load while new words are being fetched. The frequency-derived labels on online additions are estimates, not official CEFR certifications. Public services may rate-limit, change, or return imperfect translations/examples.

## Card details

- Written word and Turkish meaning.
- IPA pronunciation (General American-based from the bundled pronunciation lexicon where available).
- Example sentence.
- Text-to-speech button using Android's English speech engine.

The offline pronunciation pack uses CMU Pronouncing Dictionary pronunciations converted from ARPABET to IPA. For words with multiple pronunciations, the first listed pronunciation is used.

## Existing features retained

- Home-screen widget with the current English word and Turkish meaning.
- Manual next-word button.
- Optional screen-wake listener that changes the current word.
- Local history with date and time.
- A1, A2, B1, B2, C1, and All filters.
- Seen-word tracking; after a level's unseen words are exhausted, the deck cycles through that level again instead of stopping.

## Build

1. Install Android Studio.
2. Extract this ZIP and open the `WordWake` folder.
3. Allow Android Studio to install Android SDK Platform 35 and required Gradle components.
4. Run the `app` configuration on an Android device or emulator.

Project settings: Android Gradle Plugin 8.7.3, Kotlin 2.0.21, JDK 17, minimum Android 8.0 (API 26), target Android 15 (API 35), version 5.0.0.

This ZIP contains Android Studio source code, not a prebuilt APK. This environment does not include the Android SDK/Gradle build toolchain, so the project could not be compiled or device-tested here.

## Online services

- Datamuse API — candidate word discovery: https://api.datamuse.com/
- Free Dictionary API — English pronunciations/definitions/examples: https://dictionaryapi.dev/
- MyMemory — English-to-Turkish translation: https://mymemory.translated.net/

## Vocabulary and pronunciation data acknowledgements

- The local frequency ranking is derived from TextBlob's English spelling-frequency data (`en-spelling.txt`), whose file notes Project Gutenberg texts and Wiktionary/British National Corpus frequency sources.
- IPA pronunciation data is based on the CMU Pronouncing Dictionary (General American ARPABET pronunciations converted to IPA): https://github.com/cmusphinx/cmudict
- TextBlob project: https://github.com/sloria/TextBlob

The packaged data is used as a learner-oriented offline starter pack. WordWake's level bands and generated fallback examples should not be treated as a substitute for a professionally curated dictionary or official CEFR assessment list.
