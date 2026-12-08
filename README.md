# Call Mate Community

Call Mate helps people who cannot speak or find phone conversations difficult make calls using text. Type what you want to say, choose an assistant and follow the conversation live. You can send private notes during a call and review the outcome afterwards.

**[Download the Android APK](https://github.com/jenoleap/CallMate/releases/latest)** · Android 8 or later · [Licence](LICENSE)

The app is free for personal communication, including at work. It connects to a server you or a trusted helper run. Hosting, Twilio phone numbers, calls and Gemini usage may cost money. This download includes no calling credit or shared account.

## On your phone

1. Install the signed APK from Releases. The app appears as **Call Mate Community**.
2. Tap **Set up** on the dial pad. Import a connection file from your trusted server operator, or enter the HTTPS address and app access token. Keep that token private. Twilio and Gemini credentials belong only on the server.
3. Choose a language and listening mode, enter a number with its country code and type the instructions. Review the details before you confirm a call. For a first test, use a consenting contact.

You can type without using the microphone. Contacts and spoken instructions are optional. If you need help setting up the server, share the next section with a trusted helper.

## Run a server for one person

Use one isolated instance per person. Anyone with its app token can access that person's call history and initiate calls. You need a host with Docker Compose, a domain pointing to it, public ports 80 and 443, a voice-enabled Twilio number and Gemini API access.

```sh
git clone https://github.com/jenoleap/CallMate.git
cd CallMate/server
cp .env.example .env
chmod 600 .env
openssl rand -hex 32
```

Save the generated random value as `APP_ACCESS_TOKEN` in `.env`. Use a different token for each server. Fill in the following settings.

| Setting | What to enter |
| --- | --- |
| `DOMAIN`, `PUBLIC_BASE_URL` | Your hostname and the corresponding HTTPS URL, for example `assistant.example.com` and `https://assistant.example.com` |
| `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_PHONE_NUMBER` | Credentials for your own Twilio account and its voice-enabled number in international format |
| `GEMINI_API_KEY`, `GEMINI_LIVE_MODEL`, `GEMINI_NOTE_MODEL` | Your Gemini API key and compatible live audio and text models available to your account |
| `OUTBOUND_ALLOWLIST` | Comma-separated permitted destination numbers, including + and country code. An empty list blocks outbound calls. |
| `MAX_DAILY_CALLS` | Maximum outbound attempts per UTC day, initially 10 |

```sh
docker compose up -d --build
docker compose ps
```

Caddy serves HTTPS and proxies WebSockets to the app. Check `https://YOUR-DOMAIN/health` for `{"status":"ok"}`. For incoming calls, set the Twilio number's incoming voice webhook to HTTPS POST at `/voice` and the status callback to POST at `/voice/status` on this host. Outbound calls supply their own callback URLs.

The operator can provide the URL and app token privately or create a local JSON file with this structure. Replace both placeholders and transfer it securely. Remove spare copies after import.

```json
{"server":"https://assistant.example.com","token":"REPLACE_WITH_YOUR_OWN_RANDOM_APP_TOKEN"}
```

## Privacy and control

The server processes call audio and instructions with Twilio and Google Gemini. Outbound calls request recording from Twilio. The server stores call history, transcripts and settings in its data volume. The operator controls that data. Explain the AI assistance and recording to participants and obtain the necessary consent before calling. Use your own voice only for optional voice enrolment.

Keep credentials, connection files, recordings and databases private. If an app token is exposed, replace it in `.env`, run `docker compose up -d --force-recreate app` and reconnect the phone. Remove private details before reporting issues.

## Build and test

On Windows with Android Studio's JBR, Android SDK platform 37 and Build Tools 36.0.0, run `./build.ps1` in PowerShell from the repository root. This creates a debug APK with empty service and pairing addresses. Release signing uses a separate keystore supplied by the builder. The Android application ID is `lk.callmate.community`.

For server tests, use a clean Python 3.12 virtual environment in `server` without production credentials.

```sh
python -m pip install -r requirements.txt
python -m unittest discover
```

## Sharing Call Mate

The [Community Licence](LICENSE) allows free individual communication, accessibility support and non-commercial sharing. Commercial integration, resale and paid hosting require separate written permission. Contact [Jenoleap](https://github.com/jenoleap) for commercial licensing. To suggest an accessibility improvement, open a GitHub issue with an example using fictional data.
