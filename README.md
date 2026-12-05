# Desktop Launcher

Launcher Android gabungan **iOS + Samsung DeX**.

## Tampilan
- **Taskbar ala DeX**: penuh di bawah (menutup area navigasi), tombol Aplikasi, app yang disematkan/terbuka dengan garis indikator, tray Wi-Fi/baterai, lonceng dengan badge jumlah notifikasi, jam + tanggal
- **Ikon squircle ala iOS**: semua ikon dipotong ke bentuk superellipse yang seragam
- **Material iOS** terang/gelap mengikuti mode sistem
- **Widget iOS**: jam analog (detik oranye), kalender, cincin baterai. Portrait di atas, landscape di kanan (ikon desktop di kiri seperti DeX)

## Panel
- **Drawer DeX** rounded di tengah: pencarian iOS, baris *Saran* (app terakhir), grid semua app; wallpaper diblur bila didukung ROM
- **Notifikasi**: kartu iOS, ketuk untuk membuka, geser untuk hapus, *Hapus semua* (perlu izin akses notifikasi)
- **Control Center iOS**: mode pesawat, data, Wi-Fi, Bluetooth, senter (langsung), rotasi otomatis, slider kecerahan & volume, Jangan Ganggu

## Lainnya
- Tahan ikon: buka, buka di jendela (freeform dipaksa), sematkan, tambah ke layar utama, info, hapus
- Geser taskbar ke bawah untuk menyembunyikan; ketuk handle untuk menampilkan
- Geser ke atas di home = drawer, geser ke bawah = notifikasi
- `SECONDARY_HOME` untuk display eksternal

## Build
GitHub Actions → artifact `Desktop-Launcher-apk`.
