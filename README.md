# 🎯 KodSling

**KodSling** is a vibrant, interactive 2D physics-driven educational word puzzle game designed for children. Players pull back on an elastic slingshot band to launch letter coins into target holes to spell out words matching emoji illustrations. 

Built natively in Kotlin using Android's high-performance 2D Canvas API, dynamic PCM audio synthesis, and built-in Text-to-Speech (TTS).

---

### 📥 Direct Download (.apk)
Click below to download and install the Android application directly on your phone:

👉 **[📲 Download KodSling.apk (Latest Release)](https://github.com/Hajoshkod/KodSling/releases/latest/download/KodSling.apk)**  
*(Or browse all releases on the [GitHub Releases Page](https://github.com/Hajoshkod/KodSling/releases))*

---

## 📱 Screenshots

<p align="center">
  <img src="screenshots/gameplay.jpg" width="280" alt="Main Gameplay Screen" />
  <img src="screenshots/word_length_settings.jpg" width="280" alt="Word Length Settings" />
  <img src="screenshots/sound_settings.jpg" width="280" alt="Sound Helper Settings" />
</p>

---

## ✨ Features

- 🎯 **Physics-Driven Slingshot Mechanics**: Realistic gravity, air drag, elastic band tension, coin collisions, trajectory preview dots, and magnetic target hole attraction.
- 🎨 **Pure 2D Canvas Rendering**: Zero heavy 3D game engines — crisp, lightweight, resolution-independent rendering at 60 FPS.
- 🔊 **Procedural Audio Synthesis**: Real-time sound effects (pops, bounces, giggles, cheers) synthesized programmatically using Android's `AudioTrack` API without bulky audio assets.
- 🗣️ **Child-Friendly Text-to-Speech**: Integrated speech synthesis configured with custom pitch and rate to read out words dynamically.
- 📚 **Rich Emoji Word Dictionary**: Categorized pool of 3-letter and 5-letter words mapped to recognizable emoji illustrations (e.g., `CAT🐱`, `DOG🐶`, `CAR🚗`).
- 🌟 **Star Progression & Bonus Mini-Games**: Earn stars for correct spelling and unlock bonus mini-games:
  - 🎈 **Balloon Pop**: Physics-based balloon popping with shockwaves and particle shred effects.
  - 🚘 **Catch the Vehicle**: Interactive multi-lane vehicle identification mini-game.
- 👤 **Multi-User Profile Persistence**: Multi-player progress tracking backed by `SharedPreferences`.
- 📱 **Minimal Round Adaptive Launcher Icon**: Sleek modern vector icon design compatible with Android 8.0+ adaptive icon standard.

---

## 🛠️ Tech Stack & Architecture

- **Language**: Kotlin 1.9+
- **Min SDK**: Android 7.0 (API 24+) | **Target SDK**: Android 14 (API 34)
- **UI & Graphics**: Custom `android.view.View` + `android.graphics.Canvas`
- **Physics**: Custom 2D rigid-body vector physics engine (`PhysicsEngine.kt`)
- **Audio**: `android.media.AudioTrack` + `android.speech.tts.TextToSpeech`
- **Build System**: Gradle Kotlin DSL (`build.gradle.kts`)

```
com.kodsling
 ├── MainActivity.kt        # System UI fullscreen mode & TTS integration
 ├── GameView.kt            # Core canvas game engine & user interaction loop
 ├── PhysicsEngine.kt       # Trajectory prediction, gravity, drag & coin physics
 ├── BonusGames.kt          # Balloon Pop & Vehicle Catching mini-games
 ├── CongratsOverlay.kt     # Animated victory card & spelling highlight
 ├── UserManager.kt         # Profile persistence via SharedPreferences
 └── Words.kt               # Word dictionary & emoji mappings
```

---

## 🚀 Getting Started

### Prerequisites
- Android Studio Jellyfish (2023.3.1) or newer
- JDK 17
- Android SDK 34

### Building & Running
1. Clone the repository:
   ```bash
   git clone https://github.com/YOUR_USERNAME/KodSling.git
   ```
2. Open the project in **Android Studio**.
3. Build and run on an Android device or emulator:
   ```bash
   ./gradlew :app:assembleDebug
   ```

---

## 👨‍💻 Developer & Credits

Developed by **Hajoshkod** // 2026

---

## 📄 License
Distributed under the MIT License. See `LICENSE` for more information.
