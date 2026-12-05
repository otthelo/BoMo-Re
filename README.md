# BoMo Reader (Manga, Ebook EPUB, & PDF Reader)

Aplikasi Android berbasis **Kotlin + Jetpack Compose** untuk membaca **Manga Online** (dengan Auto-Bypass tanpa server VPN eksternal), **Ebook (EPUB)**, dan **PDF** dalam satu aplikasi.

---

## Fitur Utama

### 1. Manga Reader & Auto-VPN Bypass
- **Auto-Bypass Tanpa Server VPN Eksternal**:
  - **DNS-over-HTTPS (DoH)** internal (Cloudflare `1.1.1.1`, Google `8.8.8.8`, Quad9 `9.9.9.9`) untuk melewati pemblokiran DNS ISP.
  - **SNI / DPI Fragmentation** (`DpiBypassSocketFactory`) untuk memecah paket awal TLS `ClientHello`.
  - **Auto-VPN Lokal (`VpnService`)**: Tunnel DNS lokal (`10.10.0.1`) yang bisa diaktifkan/matikan dengan satu ketukan.
- **Manajemen Sumber Manga**:
  - Tampilan awal berupa **Grid Logo Sumber** lengkap dengan kolom pencarian sumber dan tombol **Tambahkan Sumber**.
  - Sumber bawaan: **E-Hentai** (`https://e-hentai.org/`) dan **nhentai** (`https://nhentai.net/` via REST API v2), serta mendukung penambahan link situs manga lainnya.
- **Grid Sampul, Daftar Episode, & Favorite**:
  - Menampilkan daftar manga dalam bentuk kotak-kotak sampul, lengkap dengan pencarian dan paginasi.
  - Otomatis menampilkan **Daftar Episode / Chapter** terlebih dahulu jika manga memiliki beberapa episode.
  - **Manga Favorite**: Tekan lama sampul manga (atau gunakan tombol hati di dalam Reader / halaman Episode) untuk memasukkan atau menghapus dari daftar **Manga Favorite**.
- **Manga Reader**:
  - Mendukung mode baca **Vertikal (Scroll)** dan **Horizontal (Geser)** dengan dukungan *pinch-to-zoom*.

### 2. Ebook Reader (EPUB)
- **Etalase (Grup Judul & Volume)**:
  - Tombol **`+ Tambah Etalase`** untuk mengelompokkan ebook berdasarkan judul seri dan volume.
  - Mendukung **Rename Etalase**, **Hapus Etalase** (file ebook tetap aman), serta memindahkan ebook antar etalase.
- **Dukungan Ilustrasi & Tampilan Baca**:
  - Mengekstrak aset gambar/CSS dari arsip `.epub` ke cache lokal sehingga gambar ilustrasi tampil dengan benar di `WebView`.
  - Pengaturan tema baca (**Terang**, **Sepia**, **Gelap**) dan ukuran huruf (`14px`–`26px`), serta menyimpan progres bab terakhir secara otomatis.

### 3. PDF Reader
- **Performa Native**: Menggunakan `android.graphics.pdf.PdfRenderer` dengan cache bitmap, *pinch-to-zoom*, dan penyimpanan halaman terakhir yang dibaca.
- **Share PDF ke WhatsApp & Email**: Menggunakan `FileProvider` untuk membagikan file PDF langsung ke **WhatsApp**, **Email**, atau aplikasi lainnya.
- **Default PDF Reader**: Terdaftar dengan `ACTION_VIEW` (`application/pdf`) sehingga dapat dipilih sebagai aplikasi pembaca PDF default di HP Android.

### 4. Navigasi & Setting
- **4 Tab Navigasi Bawah**: `Manga`, `Ebook`, `PDF Reader`, dan `Setting`.
- **Gestur Edge-Swipe**:
  - Geser dari sisi kiri/kanan layar ke arah tengah untuk **Back**.
  - Geser **2x** dari sisi layar ke tengah di halaman utama untuk **Exit** (keluar aplikasi).
- **Menu Setting Lengkap**:
  - Pengaturan **Mode Gelap** (*Ikuti Sistem*, *Mode Terang*, *Mode Gelap*).
  - Pengaturan default **Mode Membaca Manga** (*Vertikal* / *Horizontal*).
  - Pengaturan default **Mode Reading Ebook** (*Tema* & *Ukuran Huruf*).
  - Pengaturan **Auto-VPN Lokal**, **DoH Internal**, **SNI/DPI Bypass**, dan pilihan **Server DoH**.

---

## Tech Stack
- **Bahasa & UI**: Kotlin, Jetpack Compose, Material 3
- **Networking & Parsing**: OkHttp + `okhttp-dnsoverhttps`, Jsoup, Android `VpnService`, Coil
- **Penyimpanan Lokal**: Jetpack DataStore Preferences + Kotlinx Serialization
- **Reader Engine**: Android `PdfRenderer` (PDF), `ZipFile` + `Jsoup` + `WebView` (EPUB)

---

## Struktur Proyek
- `app/src/main/java/com/bomore/reader/network/` — `BypassNetworkClient`, `DpiBypassSocketFactory`, `BypassVpnService`
- `app/src/main/java/com/bomore/reader/manga/` — `MangaRepository` (E-Hentai, nhentai API v2, & parser generik)
- `app/src/main/java/com/bomore/reader/ui/manga/` — `MangaHomeScreen`, `MangaBrowserScreen`, `MangaChapterListScreen`, `MangaFavoritesScreen`, `MangaReaderScreen`
- `app/src/main/java/com/bomore/reader/ui/library/` — `LibraryScreen` (Ebook + Etalase & PDF)
- `app/src/main/java/com/bomore/reader/ui/reader/` — `PdfReaderScreen`, `EpubParser`, `EpubReaderScreen`
- `app/src/main/java/com/bomore/reader/ui/settings/` — `BypassSettingsScreen`
- `app/src/main/java/com/bomore/reader/ui/common/` — `EdgeSwipeBackContainer`

---

## Cara Build APK
1. **Android Studio**: Buka folder proyek ini di Android Studio, tunggu Gradle sync selesai, lalu pilih **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
2. **GitHub Actions**: Push repositori ke GitHub; workflow di `.github/workflows/build-apk.yml` akan otomatis mem-build `app-debug.apk` yang bisa diunduh dari tab **Actions**.
