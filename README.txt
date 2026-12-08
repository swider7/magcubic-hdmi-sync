=== MAGCUBIC X7 HDMI A/V SYNC (Android 14) ===

Ten archiwum zawiera gotowy projekt Android z automatycznym budowaniem pliku APK w chmurze (GitHub Actions).

METODA 1 (NAJSZYBSZA - BEZ INSTALACJI ANDROID STUDIO):
1. Rozpakuj ten plik ZIP na swoim komputerze.
2. Wejdz na https://github.com i zaloguj sie (darmowe konto).
3. Utworz nowe repozytorium (np. "magcubic-hdmi-sync").
4. Przeslij rozpakowane pliki i foldery do repozytorium (pamietaj tez o ukrytym folderze ".github/workflows/build-apk.yml" - najlatwiej wrzucic przez git lub GitHub Desktop, albo utworzyc plik .github/workflows/build-apk.yml bezposrednio na stronie GitHub).
5. Wejdz w zakladke "Actions" w repozytorium -> poczekaj ok. 2 minuty az workflow "Build Magcubic X7 APK" zakonczy sie na zielono.
6. Kliknij w zakonczone zadanie i na dole strony w sekcji "Artifacts" pobierz gotowy plik:
   MagcubicHdmiSync-debug-apk.zip -> w srodku znajduje sie gotowy plik app-debug.apk!

METODA 2 (LOKALNIE W ANDROID STUDIO):
1. Rozpakuj ten plik ZIP.
2. W Android Studio wybierz "Open" i wskaz rozpakowany folder.
3. Po synchronizacji Gradle wybierz: Build -> Build Bundle(s) / APK(s) -> Build APK(s).
4. Plik APK pojawi sie w: app/build/outputs/apk/debug/app-debug.apk

INSTALACJA NA MAGCUBIC X7:
- Skopiuj app-debug.apk na pendrive USB i uruchom w menedzerze plikow na projektorze, LUB
- Zainstaluj przez Wi-Fi ADB:
  adb connect <IP_PROJEKTORA>:5555
  adb install -r app-debug.apk
