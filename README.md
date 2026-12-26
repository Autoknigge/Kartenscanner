# Karten-Scanner

Android-App von autoknigge.de: Visitenkarten fotografieren, Text auf dem Handy erkennen, als Kontakt speichern. QR-Codes (vCard/MeCard) lesen und den eigenen QR-Code erzeugen und teilen.

- Texterkennung: Google ML Kit (Modell in der App, läuft ohne Internet)
- QR lesen: Google Code Scanner (Play-Dienste)
- QR erzeugen: ZXing
- Werbung: Google AdMob (Banner unten, gelegentlich Vollbild)
- Build: GitHub Actions (`.github/workflows/build.yml`), Signierung über Secrets
  `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`; optional `ADMOB_APP_ID`, `ADMOB_BANNER_ID`, `ADMOB_INTER_ID`.
