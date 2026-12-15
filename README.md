# SwasthPass

**100% On-Device AI Personal Health Passport for Android**

SwasthPass turns physical prescriptions, eye exams, lab reports, discharge summaries, bills, and voice consultation notes into an organized, longitudinal **Health Vault** — running inference, OCR, embeddings, speech transcription, and clinical review **entirely on your phone** with zero cloud medical-data upload.

---

## Core Design Principles

- **Offline & Private by Design:** Document preprocessing, OCR, VLM/LLM inference, vector indexing, PDF summary generation, and medication reminders run locally inside app-private storage (`files/health_vault/`).
- **Verified vs. Unverified Separation:** AI/OCR extractions are staged with mandatory three-state confidence labels (`RECOGNIZED`, `NEEDS_CONFIRMATION`, `UNREADABLE`) and must pass explicit human verification in `DocumentReviewActivity` before becoming verified Health Vault records or active medication schedules.
- **No Silent Guesswork:** Never invents confidence scores, never auto-substitutes handwritten medicine names or doses, and refuses to compare biomarker values across dates when units are incompatible.
- **Reversible Vault Actions:** Individual Vault records move safely to `.vault_trash/` with instant **Undo** and a **Recently Deleted** restore sheet instead of immediate permanent deletion.

---

## Five Core Personal Health Features

Accessible directly from the **Home Dashboard (Care & Insights)** and unified inside [ClinicalHubActivity.kt](app/src/main/java/com/nexa/demo/activity/ClinicalHubActivity.kt):

1. **Health Journey** ([HealthJourneyEngine.kt](app/src/main/java/com/nexa/demo/health/HealthJourneyEngine.kt), [BiomarkerTrendView.kt](app/src/main/java/com/nexa/demo/ui/BiomarkerTrendView.kt))
   - Automatically aggregates biomarkers across dated lab reports and verified archive extractions.
   - Charts chronological trends, highlights values outside each report's reference range, blocks false comparisons across mixed units, explains changes in plain language, and links every data point back to its original report and archived scan image.

2. **Medicine Companion** ([MedicineCompanionEngine.kt](app/src/main/java/com/nexa/demo/health/MedicineCompanionEngine.kt), [MedicationReminderReceiver.kt](app/src/main/java/com/nexa/demo/health/MedicationReminderReceiver.kt))
   - Extracts medicines, strengths, dosages, frequencies, durations, and instructions from prescriptions and Vault protocols.
   - Holds extracted items as **Pending Confirmation** until you review and confirm the schedule — never auto-activating unverified prescriptions or changing doses.
   - Translates shorthand (`OD`, `BD`, `TDS`, `1-0-1`, `PC`, `AC`, `HS`, `SOS`) into plain-language guidance, tracks **Active / Completed / Discontinued** status, flags cross-prescription inconsistencies, and schedules offline local reminders via `AlarmManager`.

3. **Doctor Visit Assistant** ([DoctorVisitAssistant.kt](app/src/main/java/com/nexa/demo/health/DoctorVisitAssistant.kt))
   - Compiles a configurable (6-month or full-history) clinical brief summarizing recent lab highlights, active and pending medications, allergies/conditions, and unresolved record conflicts.
   - Generates discussion questions grounded in your records, lets you add/remove personal concerns, and exports a multi-page offline PDF (`android.graphics.pdf.PdfDocument`) shareable through `FileProvider` after your review.

4. **Emergency Health Card** ([EmergencyHealthCardStore.kt](app/src/main/java/com/nexa/demo/health/EmergencyHealthCardStore.kt))
   - One-tap offline access from Home to blood group, known allergies, current medicines, medical conditions, emergency contact (with one-tap dial), and critical notes.
   - Explicitly separates **User-Verified** facts from **Unverified** Vault/AI-extracted suggestions so clinicians never mistake unconfirmed OCR output for confirmed medical history.

5. **Health Record Checker** ([HealthRecordChecker.kt](app/src/main/java/com/nexa/demo/health/HealthRecordChecker.kt))
   - Audits saved Vault records and verified extractions across documents to detect conflicting medicine strengths, conflicting instructions, overlapping/duplicate entries, incompatible lab units, anomalous dates, and mismatched patient names.
   - Displays exact conflicting source files for inspection and lets you confirm which record is current or flag the item for your doctor.

---

## Architecture Overview

```mermaid
flowchart LR
    U["User Inputs (Camera · Gallery · Voice · Chat)"] --> PR["PipelineRouter"]

    subgraph AI["On-Device Inference Stack (Zero Cloud Sync)"]
        OCR["PaddleOCR (NPU)"]
        VLM["OmniNeural-4B Vision (NPU)"]
        LLM["Gemma 4 E2B (LiteRT-LM) / Qwen3-4B"]
        ASR["Parakeet ASR (NPU)"]
        EMB["EmbedGemma (NPU RAG)"]
    end

    PR --> OCR
    PR --> VLM
    PR --> LLM
    PR --> ASR
    LLM <--> EMB
    VLM <--> EMB

    OCR --> REV["DocumentReviewActivity (Human Verification)"]
    VLM --> REV
    REV --> HV["Health Vault (Markdown · Archives · .vault_trash)"]
    ASR --> HV

    subgraph HUB["5 Core Care & Insights Features (ClinicalHubActivity)"]
        HJ["Health Journey (Biomarker Trends)"]
        MC["Medicine Companion (Confirmed Rx & Reminders)"]
        DV["Doctor Visit Assistant (Offline PDF Brief)"]
        EC["Emergency Health Card (Offline SOS Profile)"]
        RC["Health Record Checker (Conflict Audit)"]
    end

    HV --> HJ
    HV --> MC
    HV --> DV
    HV --> EC
    HV --> RC
```

---

## Medical Document Intelligence Pipeline

A modular, non-destructive verification pipeline built under `com.nexa.demo.docai`:

```mermaid
flowchart TD
    CAP["Document Capture (Camera / Gallery)"] --> PREP["ImagePreprocessor (Archives Original · Blur/Skew/Contrast Check)"]
    PREP --> QUALITY{"Quality Sufficient?"}
    QUALITY -- "No" --> RETAKE["Prompt Retake (Original Preserved)"]
    QUALITY -- "Yes" --> OCRL["OcrLayoutEngine (Layout-Ordered Reading & Tables)"]
    OCRL --> CLS["DocumentClassifier & HandwritingAssessor"]
    CLS --> HW{"Handwriting / Unclear OCR?"}
    HW -- "Yes (Auto-Upgrade on Snapdragon)" --> VLMEXT["OmniNeural-4B Vision (Direct Image JSON Extraction)"]
    HW -- "No (Clean Printed)" --> LLMEXT["DocumentSchemas Extraction (Gemma 4 / LLM / VLM)"]
    VLMEXT --> VAL["ExtractionValidator (Sign · Decimal · OD/OS · Unit · Conflict Checks)"]
    LLMEXT --> VAL
    VAL --> REVIEW["DocumentReviewActivity (Zoomable Source · 3-State Confidence · Inline Edit)"]
    REVIEW -- "User Confirms" --> VAULT["VerifiedVaultWriter (Archive JSON + Vault Markdown + Timeline)"]
```

---

## On-Device AI Stack & Smart Memory Management

Configured in [model_list.json](app/src/main/assets/model_list.json) and routed by [PipelineRouter.kt](app/src/main/java/com/nexa/demo/pipeline/PipelineRouter.kt):

| Role | Model | Runtime / Hardware |
| :--- | :--- | :--- |
| Primary Conversational LLM | **Gemma 4 E2B** (`gemma-4-E2B-it.litertlm`) | Google AI Edge `litertlm-android` (`0.10.2`) · GPU / CPU |
| Multimodal Vision & Handwritten Reading | **OmniNeural-4B Vision** (`omni-neural`) | Nexa SDK (`0.0.24`) · Qualcomm Snapdragon NPU / VLM |
| Fallback Local Text LLM | **Qwen3-4B Instruct** (`Qwen3-4B-Instruct-2507`) | Nexa SDK (`0.0.24`) · Snapdragon NPU / CPU / GPU |
| Document OCR | **PaddleOCR** (`paddleocr`) | Nexa SDK (`0.0.24`) · Snapdragon NPU |
| Voice Note Transcription | **Parakeet ASR** (`parakeet-tdt-0.6b-v3-npu`) | Nexa SDK (`0.0.24`) · Snapdragon NPU |
| Semantic Vault Embeddings | **EmbedGemma** (`embeddinggemma-300m-npu`) | Nexa SDK (`0.0.24`) · Snapdragon NPU |

**Key Device Engineering Highlights:**
- **Serialized Model Lifecycle (`modelLoadMutex`):** Prevents concurrent allocation of multi-GB models (e.g., `Gemma 4 E2B` + `OmniNeural-4B`), automatically releasing conflicting heavy weights before loading NPU Vision to avoid Android `lowmemorykiller` kills.
- **Hybrid Accuracy + Full LLM Continuity:** When handwriting or unclear OCR is detected during scanning, SwasthPass automatically upgrades to `OmniNeural-4B Vision`, and keeps full Health Vault RAG chat, voice transcript analysis, and background organization active directly on `OmniNeural-4B`.

---

## Health Vault Directory Layout

```text
files/health_vault/
├── 00_Inbox/             # Newly captured notes & transcripts awaiting organization
├── 01_Body_Systems/      # Lab baselines, Eye/ENT, Cardio, Ortho, Neuro records
├── 02_Timeline/          # Chronological clinical events
├── 03_Protocols/         # Prescriptions, active medications & care plans
├── 04_System_Prompt/     # Record keeper instructions
├── 99_Archives/          # Untouched source images & verified_extraction.json provenance
└── .vault_trash/         # Soft-deleted items + restore metadata
```

---

## Project Structure

```text
SwasthPass/
├── app/
│   ├── build.gradle.kts                     # com.swasthpass.app (minSdk 27, targetSdk 36)
│   └── src/
│       ├── main/
│       │   ├── assets/
│       │   │   ├── health_vault/            # Initial offline vault structure & baselines
│       │   │   └── model_list.json          # On-device model catalog & NPU repo configs
│       │   └── java/com/nexa/demo/
│       │       ├── MainActivity.kt          # Obsidian UI shell, RAG chat, Vault & model lifecycle
│       │       ├── WelcomeActivity.kt       # Onboarding entry screen
│       │       ├── activity/                # ClinicalHubActivity, DocumentReviewActivity,
│       │       │                            # DocumentScannerActivity, FileContentActivity
│       │       ├── docai/                   # 9-stage zero-regression Document AI pipeline
│       │       ├── health/                  # 5 Core Health Features & offline PDF/reminder engines
│       │       ├── engine/                  # Gemma4Engine (LiteRT-LM wrapper)
│       │       ├── pipeline/                # PipelineRouter & Snapdragon hardware detection
│       │       ├── vault/                   # VaultPipeline, SemanticVaultIndex, VaultUiHelper
│       │       └── ui/                      # BiomarkerTrendView, ZoomableDocumentImageView, DotMatrix
│       └── test/java/com/nexa/demo/         # 12 JUnit suites covering docai, health, routing & vault
├── gradle/libs.versions.toml
└── transform/
```

---

## Build & Test

### Requirements
- **Android Studio** / JDK 11+ (tested with Android Studio JBR)
- **Android SDK** (`compileSdk 36`, `minSdk 27`)
- ARM64 Android device recommended for on-device NPU/GPU model execution (Qualcomm Snapdragon Hexagon HTP runtime assets for v79/v81/v85 are packaged automatically by the Nexa SDK).

### Commands

```bash
# Build debug APK
./gradlew assembleDebug

# Run all 12 unit test suites (54 unit tests)
./gradlew testDebugUnitTest

# Build + run unit tests offline (after initial Gradle sync)
./gradlew assembleDebug testDebugUnitTest --offline
```

---

## Safety & Medical Disclaimer

SwasthPass is a personal health record organizer and on-device clinical information assistant. Automated OCR and AI extractions are informational drafts until reviewed and confirmed by the user, and do not replace professional medical advice, diagnosis, or clinical judgment.

---

## License

Built with [Nexa Android SDK](https://docs.nexa.ai/) (`ai.nexa:core:0.0.24`, Apache 2.0 source headers preserved) and Google AI Edge `litertlm-android` (`0.10.2`).
