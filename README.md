# Desktop Launcher

Launcher Android desktop (v4.0.0) dengan desain final: glass DeX style, landscape & portrait.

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
