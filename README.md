# Desktop Launcher

Launcher Android desktop (v5.0.1) dengan desain final: glass DeX style, landscape & portrait.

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
