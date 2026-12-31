# Speech packs: dictation without a connection

The Android app can write down speech on the phone itself. The engine is TinyASR, inside the app. Its
models come as five speech packs, one per group of languages, which a person downloads in Settings under
Offline dictation. Nothing is downloaded without that tap, and the size is shown before it.

## Which way a dictation takes

`recordDictationRungs` in `android/app/src/main/java/com/fieldrepository/app/ui/RecordProseText.kt` lists
the ways in order, and the next one is used when one cannot serve the language:

1. The app's own speech pack, when the language is switched on, its pack is on the phone, and there is no
   connection or the person lets the phone write that language first.
2. The phone's on-device recogniser.
3. The phone's network recogniser, with a connection.
4. The app's own speech pack, when it did not go first.

Each language with its pack on the phone has a switch in Settings, "write on the phone first". It begins on for
Hindi, Urdu, Punjabi and Assamese, and off for Marathi, Gujarati, Odia, Tamil, Telugu,
Kannada, Malayalam and English.

A language that is not switched on, or whose pack is not on the phone, is dictated exactly as before. If the
engine fails for a language, that language goes to the second way until the app is started again.

## Languages

The list is `SPEECH_LANGUAGES` in `speech/SpeechLanguages.kt`, one row per language, the same in both
portals. A row can be switched on only with a measured score beside it; without one the app stops at start.
Thirteen are on: Hindi, Urdu, Punjabi, Marathi, Bengali, Gujarati, Odia, Assamese, Tamil, Telugu, Kannada,
Malayalam and English; their scores stand in the list. Bengali has a pack of its own and is measured at 13.9 %
word errors read live, where the sherpa-onnx engine has 33.9 %. Assamese is measured at 20.4 % word errors
over 349 sentences, where the sherpa-onnx engine has 45.4 %. Tamil is measured at 27.4 % word errors; some of its recordings say
the sentence two or three times where the reference has it once, and without the 13 most affected it is 23.0 %.
The engine recognises Hindi, Marathi, Urdu, Bengali, Gujarati, Punjabi, Odia, Assamese, Tamil, Telugu,
Kannada, Malayalam and English. It has no Nepali, Sanskrit, Konkani, Manipuri, Kashmiri or Sindhi, so they
are never offered with it. Urdu and Assamese are in the dictation menu only when their pack is on the phone.

## The packs

| Artifact | Download | On the phone | Languages used |
|---|---|---|---|
| `tinyasr-hi-mr-ur-0b8ad96c` | 33,782,443 bytes | 45,120,784 bytes | Hindi, Marathi, Urdu |
| `tinyasr-bn-0b8ad96c` | 37,771,243 bytes | 42,319,591 bytes | Bengali |
| `tinyasr-gu-bn-pa-si-or-as-0b8ad96c` | 40,227,654 bytes | 44,992,935 bytes | Gujarati, Punjabi, Odia, Assamese |
| `tinyasr-ta-te-kn-ml-0b8ad96c` | 40,686,255 bytes | 45,528,349 bytes | Tamil, Telugu, Kannada, Malayalam |
| `tinyasr-en-es-it-pt-0b8ad96c` | 34,138,702 bytes | 39,127,672 bytes | English |

Each pack is a model (`<group>.tzf.gz`) and the Silero voice detector (`silero_vad.onnx.gz`).

- **Server.** `SPEECH_PACK_ARTIFACTS` in `backend/app/services/model_artifacts.py` lists the packs beside
  the trace models, and `/api/model-artifacts/{id}/files/{name}` serves them to signed-in people of every role, with
  Range, after checking size and SHA-256. `TRACE_IMAGE_MODELS_ENABLED` does not hide them.
- **Deploy.** `backend/app/scripts/provision_model_artifacts.py` fetches them from the private model bucket,
  under `model-artifacts/<artifactId>/`, in the deploy step that also fetches the trace models. That step is
  skipped when `TRACE_IMAGE_MODELS_ENABLED` is `false`; packs already on the box stay, new ones do not come.
  All five need 187 MB on the box.
- **Phone.** The app holds the pins itself: the SHA-256 and size of the packed file and of the unpacked one.
  It checks free space first, resumes a stopped download, checks the packed file, unpacks it, checks the
  result, and only then calls the pack ready. A file that does not match is deleted and nothing is installed.
  After 15 seconds without a byte, or when the connection is lost, the card says "Waiting for the connection",
  and the download goes on by itself from the bytes already kept, after pauses of 2, 8, 20 and 60 seconds. The
  fifth failure in a row without a new byte stops it at Resume; a refusal, a wrong file or a full phone stops
  it at once, and an account the server refuses is not offered to try again. After a restart of the phone or the app it goes on when the app is opened.

## While a person speaks

Words that no longer change go into the field about every two seconds, and the form's draft keeps them, so an
app that is killed loses at most the last ones. This holds for the speech packs; the phone's own recogniser
hands its words over at the end. Every live reading begins with 0.3 seconds of very soft noise, because the
engine can miss speech that begins at once. Of 529 pieces cut short in seven languages, 15 that came back
empty gave text with it and 2 good ones became empty; it brought no words into silence, and no whole sentence
became empty. The seven are Hindi, Bengali, Tamil, Urdu, Odia, Marathi and English. In Assamese, Kannada,
Malayalam and Punjabi it is on by analogy and not measured; Gujarati and Telugu are still to be measured. The
other measurements are in designer-portal's page on hosting the speech models.

When nobody speaks, the field has to stay empty. Read live with the usual width of search (beam 4), Gujarati
wrote "હા" ("yes") into 40 of 40 sounds without speech and into 37 of 40 pauses after speech, Odia a word into
4 and 13, Malayalam into 0 and 1. Gujarati, Odia, Punjabi, Assamese and Malayalam are therefore read live with
beam 1 (`liveBeam` in `speech/SpeechLanguages.kt`): it wrote nothing in either place and costs up to one point
of word errors. The second reading, from the whole recording, keeps beam 4. Read this way, no language that is
on wrote anything into the 40 sounds, nor live into 40 pauses after speech. A device test gives every language
that is on silence and two levels of room sound, and wants an empty field.

When the app was killed while someone spoke, a line on every screen says how long the unfinished dictation is,
with "Write it down now" and "Keep for later", only for the account that spoke it. The text is offered to copy
and never put into a field by itself, because its first part may already be there.

## When nothing was understood

An empty result is not taken for silence. The recording is read a second time as a whole. Words found only then
go into the field and are shown for checking beside the recording. If there are none, the app says "Nothing was
written" and offers to play the recording, save it, speak again or delete it.

A dictation whose words may not be all is shown for checking too. At its end the app looks for sound as loud as
speech later than one second after the last word: 0.8 s of it, or 0.5 s when it is broken as speech is. An even
hum needs the 0.8 s.

Every dictation opens the engine anew. When it stopped by a fault and nothing was written, the pack goes behind
every other way for that language until it writes again; without another way it is asked again at once.

The sound is written to the app's private storage, outside backups, while the person speaks. A recording that
was not written down, needs checking, or was interrupted after two seconds or more stays there until it is
deleted, also when the app is closed. Settings, Offline dictation lists it with "Write it down now", only for the account that spoke it.
Deleting asks first, wherever it is offered, and names the recording by its time and length. The answer can be
given only after 0.7 s, so a quick second tap answers nothing, and it deletes that file and no other. When a
dictation ends without the person having asked, the phone vibrates once, if touch feedback is on.
Signing out says how many stay on the phone.

One dictation ends after four minutes. Its words are written, and the app says so and asks to tap the
microphone to go on.

## Shared with the designer portal

`speech/` under the app's package is one shared tree. It is edited in designer-portal and copied here by
`scripts/sync_common.py --manifest shared/android-speech.sha256`; the Checks workflow compares every file
with that manifest. Only `speech/portal/SpeechPortal.kt`, the button that saves a recording, is this app's.

## The engine

designer-portal's `speech-engine-android.yml` builds `craft-speech-engine-0.1.0-build-1.aar` from the pinned
TinyASR source. `scripts/ci/fetch_trace_runtime.sh` fetches it from the private model bucket into the ignored
`android/app/libs/` and checks size and SHA-256. It has libraries for arm64-v8a and armeabi-v7a only.

## The try-out build

`.github/workflows/speech-try-out.yml` builds a debug APK for an emulator: the address is
`http://10.0.2.2:8000/api/`, every language is on (`speechTryOut=true` in `android/local.properties`), and the
x86_64 library is built from the same engine source. The job fails if the production address is in the APK. Its
job `device` installs the app on an Android 13 emulator with two cores, once with 3 GB and once with 4 GB of
memory, downloads three packs from a server on the runner, dictates public sentences, and runs
`SpeechOnDeviceTest`. It also builds the app shrunk by R8, as a release is, and leaves it unsigned, because the
build refuses to sign a release with the debug key on a runner. Whoever tries it signs it on their own machine:
`apksigner sign --ks ~/.android/debug.keystore --ks-pass pass:android <file>`. `speechTryOut` beside the release
key stops the build, so a published app never has every language on.

`scripts/speech_local_backend.sh` starts the API in Docker on port 8000 with the five packs and one local
account, and prints how to sign in. The workflow's job `backend` runs it, signs in and fetches every pack in two
parts, as a stopped download would. The try-out app on an emulator of the same computer then talks to it.

## Licences

TinyASR and its models are under the Apache License 2.0, taken only from commit `c2e03f26` of
`dkaraush/tinyasr` and revision `0b8ad96c` of `TelegramMessenger/TinyASR`; versions before 29 December 2026
were under GPL-3.0 and are not used. The models were trained on YODAS v3 by ESPnet, CC BY 3.0. Silero VAD is
under the MIT licence. The credits stand in the app under the list of packs, and in [NOTICE](../NOTICE).

## How this document is kept true

| Claim | Kept true by |
|---|---|
| The order of ways to dictate | `RecordDictationRungsTest` |
| The packs, pins and languages | `speech/SpeechPacks.kt` and `speech/SpeechLanguages.kt`, held to the other portal by `shared/android-speech.sha256` |
| The server rows and the deploy | `backend/tests/test_model_artifact_download.py` and `backend/tests/test_provision_model_artifacts.py` |
| The try-out build | `.github/workflows/speech-try-out.yml` |
