# PageCraft

[![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-24%20(Android%207.0)-informational)](https://developer.android.com/)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)

**PageCraft** is a privacy-first, offline Android document scanner and PDF creator built with Kotlin and Jetpack Compose (Material Design 3). Capture pages with your camera, mix in photos from your device gallery, auto-crop and perspective-correct, enhance with filters or one-tap Auto-Adjust, sign and redact, extract text offline via OCR, and export crisp multi-page PDFs to cloud storage or messaging apps.

---

## Features

### Scanning & Page Management
- **Multi-Page Camera Scanner (CameraX):** Continuous capture with document alignment frame, toggleable grid, flash controls, and automatic edge detection.
- **Mix Camera & Gallery Photos:** Import single or multiple photos from your device using Android's zero-permission Photo Picker (`PickVisualMedia`)—either as a new PDF or inserted between existing pages.
- **ID Card 2-in-1 Layout:** Capture or pick both front and back sides of an ID card and neatly compose them onto a single A4 page.
- **Full Page Ordering:** Reorder pages, delete pages with instant Undo, or insert new camera scans, gallery images, or ID sheets at any position.

### Cropping, Filters & Enhancement
- **Auto & Manual 4-Corner Cropping:** Automatic document boundary detection paired with draggable 4-corner handles and Skia homography perspective correction (`Matrix.setPolyToPoly`).
- **One-Tap Auto-Adjust:** Histogram-based brightness, contrast, white-balance, and sharpening optimization for professional, print-ready scans.
- **Presets & Fine-Tuning:** Built-in *Original*, *Auto Pro*, *Magic Color*, *Grayscale*, *B&W Crisp*, and *Warm Paper* presets, plus manual sliders for Brightness, Contrast, Saturation, and Sharpness, with **Apply to All Pages** and hold-to-compare.

### Markup, Signatures & Offline OCR
- **Sign & Stamp:** Draw reusable handwritten signatures (saved locally) or drop date/status stamps (`APPROVED`, `SIGNED`, `PAID`, `DRAFT`, `CONFIDENTIAL`) directly onto any page.
- **Annotations & Blackout Redaction:** Highlight key passages, add freehand pen markup, or place solid opaque blackout redaction boxes over sensitive details.
- **On-Device OCR:** Extract editable text from a single page or an entire multi-page document offline using ML Kit Text Recognition, with one-tap Copy and Share. Blackout redactions are physically occluded before OCR runs so redacted text cannot leak.

### Library Organization & PDF Export
- **Folders & Search:** Organize documents into folders (`General`, `Work`, `Receipts`, `IDs`, `Medical`, `Personal`) with live filtering and search.
- **Merge & Split PDFs:** Combine multiple documents in your chosen order into a single PDF, or extract selected pages from an existing document into a new PDF.
- **Custom PDF Export & Sharing:** Configure page size (`A4`, `US Letter`, `Fit`), diagonal text watermarks, and `Page X of N` footers. Save directly to Google Drive / local storage via Android Storage Access Framework (SAF), or share via WhatsApp, Email, or the system Share Sheet.

---

## Privacy & Hardware Safety

PageCraft is designed to keep your documents private and never interfere with other apps:

| Safeguard | Implementation |
| --- | --- |
| **100% On-Device Processing** | Scanning, cropping, filtering, OCR, signing, and PDF generation all execute locally on your device. |
| **Immediate Camera Release** | CameraX binds still-photo capture only (`Preview` + `ImageCapture`) while the scanner screen is resumed, and immediately calls `unbindAll()` on `ON_PAUSE`, `ON_STOP`, and screen exit so WhatsApp and other apps always get instant camera access. |
| **Zero Microphone / Call Access** | No audio recording, audio routing, phone-state, or background service permissions are requested—and `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, and `READ_PHONE_STATE` are explicitly blocked from manifest merging. |
| **Zero Storage Permissions** | Uses the system Photo Picker (`PickVisualMedia`) for gallery imports and SAF (`CreateDocument`) for saving PDFs. |
| **No Silent Cloud Backups** | `android:allowBackup="false"` with explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml` for scans, PDFs, signatures, and the local database. |
| **Strict FileProvider Scoping** | External sharing grants read-only access solely to exported PDFs and isolated temporary ID capture cache files. |

---

## Permissions

| Permission | Purpose |
| --- | --- |
| `android.permission.CAMERA` | Required only when capturing pages or ID cards with the phone camera. Optional if you only import photos from the gallery. |

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material Design 3
- **Camera:** AndroidX CameraX (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`)
- **Database:** Room (local SQLite persistence with schema migrations)
- **Navigation & Lifecycle:** Navigation Compose, ViewModel, Kotlin Coroutines & `StateFlow`
- **Image Loading & Processing:** Coil Compose, Android Canvas/ColorMatrix/Skia homography, Android `PdfDocument`
- **On-Device OCR:** Google ML Kit Text Recognition (`com.google.mlkit:text-recognition`)

---

## Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # Navigation host, sheets & app shell
├── data/
│   ├── local/                       # Room database, entities, DAOs & migrations
│   ├── model/                       # Filter configs, crop quads, annotations & folders
│   └── repository/                  # Document, page, merge/split & signature repository
├── imaging/
│   └── DocumentImageProcessor.kt    # Auto-crop, perspective dewarp, filters & markup rendering
├── ocr/
│   └── OnDeviceOcrEngine.kt         # Offline ML Kit OCR (honors blackout redactions)
├── pdf/
│   └── PdfExportEngine.kt           # Multi-page PDF builder, watermarks, page numbers & sharing
└── ui/
    ├── ScannerViewModel.kt          # Unidirectional state management
    ├── components/                  # Crop canvas, markup canvas, signature pad, OCR, ID card & export sheets
    ├── screens/                     # Home library, Camera scanner, Workspace & Page editor
    └── theme/                       # Material 3 typography, shapes & color schemes
```

---

## Getting Started

### Prerequisites
- **Android Studio** (Ladybug or newer) with JDK 11+
- **Android SDK** `compileSdk 36`, `minSdk 24`

### Build & Run
1. Clone the repository:
   ```bash
   git clone https://github.com/<your-username>/pagecraft.git
   cd pagecraft
   ```
2. Open the project in Android Studio and let Gradle sync, or build from the command line:
   ```bash
   ./gradlew :app:assembleDebug
   ```
3. Run local JVM unit tests:
   ```bash
   ./gradlew :app:testDebugUnitTest
   ```

---

## Contributing

Contributions, bug reports, and feature requests are welcome! Feel free to open an issue or submit a pull request.

---

## License

PageCraft is free software licensed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)** — the latest version of the GNU General Public License published by the Free Software Foundation.

You are free to use, study, share, and modify this software under the terms of the GNU GPL v3.0. Distributed modifications must also remain free and open-source under the same license, and the software is provided without warranty.

- Read the full license text at [https://www.gnu.org/licenses/gpl-3.0.en.html](https://www.gnu.org/licenses/gpl-3.0.en.html)
- Download the official `LICENSE` file for your repository at [https://www.gnu.org/licenses/gpl-3.0.txt](https://www.gnu.org/licenses/gpl-3.0.txt)
