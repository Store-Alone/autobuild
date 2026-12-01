# AutoBuild 0.1.0 (Fabric 1.21.11, client-side)

Membangun dari file schematic di survival, meniru pemain: berjalan, membidik halus, klik kanan pada sisi blok tetangga.

## Pakai
1. Taruh file `.schem` / `.litematic` / `.schematic` di `.minecraft/schematics/`.
2. Tekan **B** -> tab **File**: klik schematic.
3. Tab **Bahan**: daftar bahan (ikon, butuh, punya, kurang), urut, filter, salin ke clipboard.
4. Tab **Penempatan**: isi X/Y/Z (pojok barat-utara-bawah), "Posisiku", putar 90 derajat, mirror, geser, dan lihat pratinjau per lapisan.
5. **MULAI MEMBANGUN**. **N** = jeda/lanjut, **END** = stop darurat.

## Cara kerja
- Urutan: lapisan dari bawah; blok biasa dulu, lalu yang menempel (obor, pintu, tanaman).
- Tiap blok disimulasikan dengan logika pemasangan asli game (arah tangga, setengah atas/bawah slab, hinge pintu, dll) untuk mencari posisi berdiri, sisi klik, dan titik bidik yang menghasilkan state yang sama dengan schematic.
- Blok yang menghalangi dihancurkan dengan alat terbaik (peti/blok berisi data tidak pernah dihancurkan).
- Bagian tinggi: scaffold (pillar) lalu dihancurkan lagi.
- Bahan habis: bot jeda dan menyebut bahan yang kurang. Isi inventory lalu lanjutkan (N).
- Progres = selisih schematic vs dunia, jadi bisa dilanjutkan kapan saja (sesi terakhir tersimpan).

## Belum ada
- Pratinjau hologram di dunia, ambil bahan dari chest, pengganti blok.
- Blok tanpa item (air, api, tanaman tertentu) dilewati.
- .schematic lama hanya mendukung blok umum.

Build: push ke GitHub, jalankan workflow `build`, ambil artifact `autobuild-jar`.
