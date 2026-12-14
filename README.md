# Desktop Launcher

Launcher Android desktop (v5.6.0) — landscape DeX style klasik (landscape-only).

## Baru di v5.6.0
- **Mode portrait dihapus total sampai bersih**: launcher kembali landscape-only (`sensorLandscape`) — kode iOS paged home, App Library, panel kategori, dan semua cabang portrait dibuang dari MainActivity (~320 baris dikurangi)
- Drawer panel glass klasik + desktop grid bebas seperti v5.4.x, tidak ada cabang `landscape`/`portrait` lagi

## Baru di v5.5.6
- **Panel kategori App Library dirapikan**: grid 5 kolom dengan ikon lebih kecil dan label 12sp (tidak lagi 4 sel raksasa), judul header lebih proporsional

## Baru di v5.5.5
- **Perbaikan lebar grid App Library**: kotak kategori kini ~45% lebar layar per kotak (2 kotak memenuhi baris dengan margin tepi kecil), ikon proporsional di dalam kotak — tidak lagi menyisakan ruang kosong besar di kiri-kanan

## Baru di v5.5.4
- **App Library makin mirip iOS asli**: kotak kategori persegi seragam (~25% lebar layar) berisi 4 ikon besar yang mengisi kotak, latar frosted glass (blur wallpaper), sudut membulat lebat, grid rata tengah dengan jarak antar kotak pas

## Baru di v5.5.3
- **Kotak kategori App Library diperkecil**: ikon grid 2x2 lebih kecil, padding dan margin kotak dirapatkan agar proporsinya mirip iOS

## Baru di v5.5.2
- **App Library ala iOS seperti referensi**: kotak kategori berisi 4 ikon (grid 2x2) dengan **label kategori di bawah kotak**, tampilan lebih bersih
- **Kategori "Baru Ditambahkan"**: 6 aplikasi yang terbaru dipasang muncul tepat setelah "Usulan"
- **Search pill pindah ke atas saat halaman App Library terbuka** (potret), kembali ke bawah di halaman home — landscape tidak berubah

## Baru di v5.5.1
- **Landscape kembali seperti semula (v5.4.x)**: desktop grid bebas (ikon + widget) dan drawer panel glass dibuka lewat geser ke atas / tombol apps — tidak ada perubahan di landscape
- **Mode iPhone (halaman app + App Library) hanya di potret**: potret tetap pakai home berhalaman tanpa drawer + App Library di halaman terakhir

## Baru di v5.5.0
- **UI ala iPhone — tanpa drawer**: semua aplikasi kini berhalaman langsung di desktop (geser kiri/kanan), tidak perlu membuka drawer lagi
- **App Library** di halaman paling kanan: kotak kategori otomatis ala iOS (Usulan, Game, Sosial & Pesan, Musik & Audio, Browser, dll.) berisi 4 ikon mini per kotak — ketuk kotak untuk membuka daftar lengkap kategorinya
- Halaman pertama tetap area widget & ikon pilihan (bebas disusun); aplikasi lain otomatis mengisi halaman berikutnya, aplikasi baru langsung muncul sendiri
- Tombol grid di taskbar sekarang membuka App Library; geser ke atas di desktop juga membukanya; pencarian tetap ada di pill bawah

## Baru di v5.4.1
- **Mode potret kembali, tampilannya sama persis dengan landscape**: layar boleh diputar bebas lagi, launcher selalu memakai layout yang sama (chip taskbar terpisah, row full-width, apps di tengah) yang menyesuaikan diri dengan lebar layar — bukan dock pill lama
- Satu setelan Ukuran UI untuk semua orientasi; ikon, widget & posisinya tetap satu set yang sama saat diputar

## Baru di v5.4.0
- **Mode portrait dihapus total — launcher kini landscape-only**: layar selalu mengunci orientasi landscape (mengikuti arah putar HP), seluruh cabang kode portrait dibersihkan dari launcher
- **Ukuran UI disatukan kembali** jadi satu setelan (menu tahan desktop → Ukuran UI) karena tinggal satu orientasi
- Jam besar (hero clock) portrait-only ikut dihapus — jam kini di taskbar & panel notifikasi
- Ikon & widget desktop kini tersimpan satu set (mengikuti layout landscape yang sudah ada — tidak berubah)

## Baru di v5.3.1
- **Fix notifikasi tidak kedetek**: kalau layanan notifikasi launcher terputus oleh sistem (sering terjadi setelah update APK atau HP di-restart), launcher kini otomatis minta sistem menyambung ulang (rebind); panel notifikasi juga menampilkan kartu "Sambungkan ulang" dengan tombol manual
- **Chip media di dock auto-hide saat idle**: saat tidak ada musik/video yang diputar, chip media di taskbar menghilang — dock lebih bersih; muncul otomatis begitu ada sesi media

## Baru di v5.3.0
- **Skala UI dipisah per orientasi**: atur ukuran UI Portrait dan Landscape secara independen (menu tahan desktop → Ukuran UI)
- **Sentuhan futuristik di portrait saja** (landscape tetap seperti yang sudah nyaman): rim highlight biru neon di panel glass (dock, drawer, search pill), page dots neon, dan **jam hero** — jam besar bergaya tipografi + tanggal + garis aksen neon di atas desktop (bisa dimatikan lewat menu)
- Konsep visual: [docs/ui-concept-futuristic.png](docs/ui-concept-futuristic.png)

## Baru di v5.2.4
- **Landscape balik ke taskbar chip terpisah** seperti sebelumnya (glass per chip, full-width, apps di tengah); portrait tetap dock pill compact
- **Drawer swipe lebih mulus di DPI tinggi (480)**: rasterisasi hardware layer per halaman dihapus (justru jadi biang tersendat di GPU Mali), perekaman ulang state animasi saat bind dikurangi, cache halaman diperbesar
- Pemisah dock portrait lebih terlihat

## Baru di v5.2.3
- **Taskbar dock compact di tengah**: pill glass tidak lagi melar full-width — lebarnya mengikuti isi dan dipusatkan di bawah (gaya dock macOS / DeX), isi terkemas rapat dengan pemisah tipis di kiri-kanan tombol apps

## Baru di v5.2.2
- **Taskbar digabung jadi satu dock glass utuh** (gaya DeX / macOS): bukan chip terpisah lagi — satu pill kaca full-width dengan sudut membulat dan pemisah tipis di kiri-kanan tombol apps, lebih rapi di semua DPI/skala
- **Notifikasi langsung naik mengisi posisi kosong**: setelah kartu digeser bersihkan atau ditekan ×, slotnya langsung dibebaskan tanpa menunggu balasan sistem — notifikasi berikutnya segera naik

## Baru di v5.2.1
- **Tanpa getaran**: semua haptic getar saat sentuh dihapus — diganti efek pantulan visual (spring bounce) saat ikon, tombol, dan panel disentuh
- Ikon desktop kini ikut menyusut & memantul lembut saat ditekan (overshoot spring ala iOS)

## Baru di v5.2.0
- **Fitur sembunyikan label ikon desktop**: tahan desktop → menu → "Sembunyikan label ikon" — ikon tampil bersih tanpa teks (bisa dinyalakan lagi kapan saja)
- **Swipe drawer lebih halus**: halaman drawer dirasterisasi sekali saat digeser (hardware layer) sehingga geser kiri/kanan tidak lagi tersendat, pool recycling diperbesar
- **Animasi & haptic ala iOS**: getaran halus (tick) saat menyentuh ikon, menekan tombol, dan saat pindah halaman drawer — plus press animation spring yang squishy

## Baru di v5.1.5
- **Reset glass ke implementasi default (GlassDrawable)**: modul `liquidglass` dihapus total dari repo — semua panel (drawer, notifikasi, QS, kalender, media) kembali memakai glass blur wallpaper bawaan launcher yang ringan
- Perbaikan lain tetap dipertahankan: bentuk ikon Sistem (adaptif), taskbar rata kanan, geser drawer mulus, backdrop blur resolusi tinggi

## Baru di v5.1.4
- Label ikon desktop dan App Drawer mendukung dua baris agar nama aplikasi panjang lebih mudah dibaca dan tidak cepat terpotong.
- Ukuran teks label App Drawer diselaraskan sedikit lebih ringkas untuk menjaga grid tetap rapi di layar portrait maupun landscape.

## Baru di v5.1.3
- **Panel pinggir tidak lagi kotak gelap solid**: tint glass semua panel (drawer, notifikasi, QS, kalender, media player) jauh lebih transparan — wallpaper terlihat jelas di balik kaca; kekuatan tint kini mengikuti setelan Buram / Seimbang / Jernih
- **Sudut panel lebih rounded**: radius glass panel pinggir & drawer dinaikkan

## Baru di v5.1.2
- **Blur window lebih halus**: backdrop wallpaper glass kini di-sample di resolusi ~280px (sebelumnya ~120px) dengan radius blur proporsional — tidak lagi blocky/berpita di layar resolusi tinggi, tetap ringan untuk Helio G85

## Baru di v5.1.1
- **Glass fork kini benar-benar terlihat**: panel memakai backdrop wallpaper blur (custom backdrop capture) — sebelumnya capture view kosong sehingga panel tampil sebagai kotak gelap polos
- **Bentuk ikon Sistem diperbaiki**: mask ikon adaptif kini diambil persis seperti render sistem (bounds ikon + `getIconMask()` otomatis terskalakan) — sebelumnya mapping manual salah skala sehingga ikon tampil kotak penuh
- Bentuk ikon Sistem tanpa gloss/rim tambahan, murni bentuk bawaan HP (API 33+, ikon non-adaptif jatuh ke squircle)

## Baru di v5.1.0
- **Liquid glass dari [Liquid-Glass-Android](https://github.com/kerenpandi71-collab/Liquid-Glass-Android)**: panel drawer, notifikasi, QS, kalender & media kini memakai library glass sungguhan (SDF refraction, blur backdrop, chromatic aberration, adaptive tint) — dimodulkan langsung ke repo
- **Bentuk ikon baru: Sistem (adaptif HP)** — ikon adaptif dimasking memakai mask bawaan device (API 33+), tanpa gloss tambahan; non-adaptif jatuh ke kotak membulat. Pilih lewat tahan desktop → menu → Bentuk ikon
- **Taskbar landscape**: kelompok kanan (notifikasi/baterai/gear/jam) kini benar-benar rata kanan
- **Geser drawer lebih mulus**: animasi stagger otomatis berhenti saat mulai menggeser, RecyclerView fixed-size + pool diperbesar
- Toolchain naik: AGP 8.10.1, Kotlin 2.0.21, Gradle 8.11.1, compileSdk 36 (untuk modul liquidglass + NDK)

## Baru di v5.0.1
- **Kaca lebih bening**: tint liquid glass diturunkan di semua panel & taskbar, lensa tepi lebih redup, wallpaper lebih terlihat (Buram / Seimbang / Jernih tetap bisa dipilih: tahan desktop → menu)
- **Panel QS bisa discroll**: isi panel dibungkus scroll — di UI scale besar atau portrait, tile, slider kecerahan & volume, dan baterai semuanya bisa diakses (tidak ada lagi yang terpotong)
- **Pintasan QS rapi di portrait**: 3 kolom di portrait, 4 kolom di landscape
- **Taskbar rapi di semua DPI/skala**: semua chip (nav, cari, media, aplikasi, notif, baterai, gear, jam) kini seragam tingginya dan rata tengah vertikal — tidak ada lagi chip naik-turun di mode portrait dengan UI scale besar

## Baru di v4.3.1
- Taskbar overlay tidak lagi kedip muncul-hilang (jendela overlay sendiri tidak dianggap launcher, perubahan ditunda 280 ms, bar tidak dibangun ulang tiap ganti app)
- Tombol aplikasi di taskbar overlay membuka **drawer melayang langsung di atas app** (cari, grid ikon, tahan = buka di jendela, tombol home = buka launcher). Tahan tombol aplikasi = buka drawer launcher
- Tombol sembunyikan / geser bawah bekerja dan statusnya diingat

## Baru di v4.3.0
- **Liquid glass**: blur wallpaper lebih halus (box blur 3 lapis + vibrancy), kilau specular di tepi atas, rim refraksi bergradasi, bayangan mengikuti sudut membulat
- **Kejernihan kaca**: Buram / Seimbang / Jernih (tahan desktop → menu)
- **Bentuk ikon**: Squircle iOS, Lingkaran DeX, Kotak membulat, Tetes air + kilau glossy dan rim tipis
- **Animasi pegas (spring physics)**: tekan ikon membal, panel muncul dengan efek morph, ikon drawer muncul berurutan, taskbar memantul halus
- **Taskbar overlay**: dock kaca melayang di atas semua aplikasi (Recent/Home/Kembali, tombol aplikasi, app terakhir + indikator aktif, notifikasi, QS, jam, baterai). Tahan ikon = buka di jendela. Geser bawah / panah untuk sembunyi, ketuk pegangan untuk muncul. Memakai layanan aksesibilitas, tanpa izin overlay atau notifikasi tetap.


## Home
- Pill **Search Google** (dengan mic) dan **Ask Perplexity AI** di kiri atas
- Ikon desktop 2 kolom di kiri, ikon bulat dengan label putih; shortcut sistem diberi badge
- Jam analog gelap dengan tick menit dan jarum detik biru di kanan atas
- Widget Android asli (AppWidgetHost) di kolom kanan, tahan untuk hapus/pindah

## Daftar aplikasi
- Panel kaca blur (wallpaper diblur bila izin baca wallpaper tersedia) di tengah, di atas taskbar
- Bagian **SYSTEM APPS**: Mirroring, Audio, Call, Contacts, SMS, Settings, Help, Widgets
- Bagian **USER APPS**: grid ikon bulat (9 kolom di landscape 1080p, otomatis menyesuaikan portrait)
- Pill **Search apps** mengambang di bawah dengan menu titik tiga

## Taskbar (chip kaca mengambang)
- Recent / Home / Kembali (perlu layanan aksesibilitas "Desktop Launcher")
- Cari, media player (cover, judul, artis, prev/play-pause/next)
- Tombol aplikasi di tengah
- Notifikasi (ikon app + badge jumlah), baterai, gear (Quick Settings), jam + tanggal, tombol sembunyikan taskbar

## Izin opsional
- Akses notifikasi: badge notifikasi + media player
- Aksesibilitas: tombol navigasi
- Akses file (Android 11+): blur wallpaper di panel kaca

## Build
GitHub Actions -> artifact `Desktop-Launcher-apk`.


## Rust native engine — migration phase 1

Build verification is run on pushes to `feature/**` as well as `main`.
- Added an ARM64 Rust `cdylib` under `rust-engine/` and a guarded Kotlin/JNI bridge.
- App Drawer search now uses Rust for native matching and ranking of app labels and package names.
- HomeGrid nearest-free-cell placement is handled by Rust, with Kotlin fallback and Rust unit coverage.
- Kotlin retains a fallback when the native library is unavailable, so unsupported ABIs do not crash the launcher.
- GitHub Actions tests the Rust crate, builds the ARM64 Android library with cargo-ndk, then packages debug and release APKs.
- This is the first migration step, not yet a claim that the entire launcher UI has been rewritten in Rust. Android lifecycle, HOME integration, widgets, notifications, and system APIs remain hosted by the existing Kotlin layer while their boundaries are migrated deliberately.
