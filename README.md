# PixelPods – AirPods Pro 2 Integration, Widget & Smart Call Enhancer für Google Pixel 8 Pro

Schlanke, werbefreie Android-App (Kotlin, Jetpack Compose, Material You Dynamic Color & Jetpack Glance) speziell für die Nutzung der **Apple AirPods Pro 2** an einem **Google Pixel 8 Pro**.

## Highlights

- **1-Tap Moduswechsel (ohne Root ab Android 16 QPR3 / Android 17):**
  Spricht direkt über Bluetooth Classic L2CAP (`PSM 0x1001`) Apples Accessory Protocol (AAP) an, um zwischen **ANC**, **Adaptivem Audio**, **Transparenz** und **Aus** zu wechseln – inklusive stufenlosem **0–100 % Regler für Adaptives Audio**.
- **Responsives Material-You-Homescreen-Widget (Jetpack Glance):**
  - **4×1 Pille:** Links/Rechts/Case-Akkustand + direkte Buttons für *ANC*, *Adaptiv*, *Transparenz*.
  - **4×2 Karte:** Alle 4 Geräuschmodi + Sync-Aktion.
  - **4×3 Pro-Karte:** Zusätzliche Schnellschalter für *Konversationserkennung*, *Call-Transparenz-Automatik* und *Mikrofon-Seite (Auto / Links / Rechts)*.
- **Quick-Settings-Kachel (`NoiseControlTileService`):**
  Direkter Moduswechsel + Akku-Anzeige in den Pixel-Schnelleinstellungen.
- **Smart Call Enhancer (Besser Telefonieren am Pixel 8 Pro):**
  - **Auto-Transparenz im Gespräch:** Wechselt bei Mobilfunk- und VoIP-Telefonaten (WhatsApp, Signal, Teams, Meet) automatisch auf Transparenz (natürliche eigene Stimme ohne Okklusion) und nach Gesprächsende zurück auf ANC/Adaptiv.
  - **Konversationserkennung im Call pausieren:** Verhindert ungewolltes Herunterregeln von VoIP-Gesprächspartnern beim eigenen Sprechen.
  - **H2-Sprachklarheit (`0x0053` Headphone Accommodations):** Hebt Sprachfrequenzen (1–4 kHz) auf dem H2-Chip an.
  - **Kopfgesten (`0x0017` IMU-Stream):** Kopfnicken nimmt eingehende Anrufe an, Kopfschütteln lehnt sie ab.
  - **Feste Mikrofon-Zuweisung (Auto / Links / Rechts)** & **1× Stiel-Drücken = Stummschalten**.

## Build & Tests

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Das installierbare Debug-APK liegt anschließend unter:
`app/build/outputs/apk/debug/app-debug.apk`
