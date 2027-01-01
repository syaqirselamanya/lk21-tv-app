# 🎬 CiteraLoka — Aplikasi Penstriman Android TV & Telefon (Bebas Iklan)

<p align="center">
  <img src="banner.png" alt="CiteraLoka TV Banner" width="700"/>
</p>

**CiteraLoka** ialah aplikasi hiburan dan penstriman kandungan filem serta siri drama dengan tema gelap **OLED Hitam Pekat + Aksen Teal (`#00D4B2`)** minimalis, direka khas untuk keselesaan tontonan pada Android TV, Google TV, Mi Box, dan telefon pintar.

---

## ✨ Ciri-Ciri Utama Terkini (CiteraLoka TV v4.0.8 & Phone v1.1.9)

- **Kestabilan Watch32 Android TV & Tema OLED Hitam Pekat (TV v4.0.8 & Phone v1.1.9)**:
  - Membaiki punca *crash* Watch32 pada Android TV (buang gelung failover tanpa henti, keutamaan proses WebView renderer, kawalan lifecycle selamat, dan skrip jambatan pemain ringan).
  - **Custom Servers (Website Lain)**: Tambah, aktif/nyahaktif, uji sambungan, dan padam pelayan tersuai daripada mana-mana laman web penstriman terus di dalam **Settings** (menyokong domain asas, template `{tmdb}`/`{season}`/`{episode}`, serta pautan `.m3u8` terus).
  - **Tema OLED Hitam Pekat (`#000000`) + Aksen Teal (`#00D4B2`)** merentasi semua skrin TV & Telefon.
- **Enjin Pemain Strim Watch32 Dinaik Taraf**: Enjin resolusi strim dipertingkat dengan pelayan utama `VidLink HD` bersama pelayan sandaran aktif (`CineSrc`, `VidEasy 4K`, `2Embed HD`, `VidSrc Auto/SU`), bekas iframe terlindung, dan sokongan kuki pihak ketiga (third-party cookies).

0. **Profil Gaya Netflix (TV v4.0.0+ — Tanpa Login)**
   * Skrin **"WHO'S WATCHING?"** pada setiap kali app dibuka. Cipta sehingga **5 profil** (nama + warna avatar) — tiada akaun, tiada login, semua disimpan pada peranti.
   * Setiap profil ada **Continue Watching** dan **algoritma cadangan** (`TOP PICKS FOR <NAMA>`) sendiri. Butang profil di bar atas untuk tukar profil, `MANAGE PROFILES` untuk edit/padam.
   * Sejarah lama (sebelum v4.0.0) dipindahkan automatik ke profil pertama yang dicipta.

1. **Enjin Dwi-Pelayan Pintar (`LK21` + `Watch32` Global + `Custom Servers`)**
   * **Auto-Fallback Pintar:** Jika domain LayarKaca21 disekat ISP atau sedang *down*, CiteraLoka secara automatik beralih ke pelayan **Watch32 (`watch32.site` / TMDB)** tanpa ralat.
   * **Katalog Lengkap & Carian Gabungan:** Menggabungkan kandungan LK21 bersama beribu-ribu filem & siri global daripada Watch32 (termasuk cerita yang tiada dalam LK21), serta pelayan tersuai pengguna daripada laman web lain.

2. **Live Hero Spotlight (16:9 Backdrop & Official ClearLogo PNG)**
   * Pentas *Hero Spotlight* berada di bahagian atas halaman skrol (ikut bergerak naik dan hilang apabila pengguna skrol ke bawah) serta **bertukar secara *live*** setiap kali fokus *D-Pad remote* bergerak ke mana-mana kad cerita.
   * Memaparkan gambar latar **16:9 Fanart/Backdrop** bersama **Official Movie/Series ClearLogo PNG** rasmi, durasi tayangan, tarikh rilis, rating IMDb, lencana sumber, dan sinopsis.

3. **Identiti Visual Rasmi (Batik Gold 'C' & TV Banner 16:9)**
   * **Ikon Aplikasi Eksklusif:** Menggunakan reka bentuk 3D reben filem melengkung huruf **'C'** bertatahkan corak songket / batik emas dengan butang play segi tiga 3D bercahaya.
   * **Android TV Leanback Banner Rasmi:** Banner paparan 16:9 beresolusi tinggi (*Ultra HD*) khas untuk baris aplikasi Leanback pada Android TV, Google TV, dan Mi Box.
   * **Integrasi Bar Tajuk Aplikasi:** Lambang Batik Gold 'C' dipaparkan bersebelahan nama CiteraLoka pada bar navigasi atas.

2. **Sistem In-App Auto-Update & Remote Config (OTA)**
   * **Kemas Kini 1-Klik Tanpa Perlu Downloader:** Apabila ada versi baharu, dialog kemas kini akan muncul secara automatik. Pengguna hanya perlu klik "KEMAS KINI" dan app akan memuat turun serta memasang APK baharu secara terus.
   * **Butang Semakan Manual:** Butang `CHECK FOR UPDATE` tersedia di dalam **Settings** untuk menyemak kemas kini bila-bila masa.
   * **Penyelarasan Domain Automatik:** Sekiranya domain asal disekat, app akan menyelaraskan `base_url` baharu secara senyap melalui `config.json` di GitHub tanpa memerlukan pengguna memasang semula app.

2. **Antara Muka Sleek Minimalis 100% English (Tanpa Emoji)**
   * Bar kategori berbentuk kotak minimalis (*Box & Name*): `LATEST`, `HOME`, `FEATURED`, `POPULAR`, `TV SERIES`, `2026`, `WESTERN`, `KOREAN`, `ACTION`, `HORROR`, `SCI-FI`, `SEARCH`, `UPDATE`.
   * Tiada ikon emoji serabut dan tiada teks Bahasa Indonesia; semua UI, genre, serta sinopsis diselaraskan dalam Bahasa Inggeris sepenuhnya dengan efek fokus aksen *Electric Teal*.

3. **Pemain Video Minimalis & Tetapan Standard Lengkap**
   * Kawalan pemain video kemas tanpa emoji: `PLAY`, `PAUSE`, `+10s`, `-10s`, `+30s`, `-30s`.
   * **Kawalan Suara Bersepadu:** `VOL +`, `VOL -`, `MUTE` dengan paparan peratusan audio pada skrin.
   * **Kelajuan Strim (Playback Speed):** Pilihan `0.75x`, `1.0x`, `1.25x`, `1.5x`, `2.0x`.
   * **Nisbah Skrin (Aspect Ratio):** Pilihan `FIT`, `ZOOM`, `FILL`.
   * **Tukar Server & Episod Langsung:** Tukar pelayan (*P2P*, *CAST*, *HYDRAX*, *Watch32*, atau *Custom Server*) atau tukar episod terus dalam pemain video.

4. **Bahagian Sambung Menonton (Continue Watching)**
   * Mengingati kedudukan detik terakhir tontonan anda secara automatik.
   * Kad paparan khas dengan bar kemajuan (*progress bar*) hijau-teal dan baki masa.
   * Klik kad untuk terus sambung tonton dari saat terakhir.

5. **Algoritma Cadangan Pintar (User Recommendation Engine)**
   * Sistem cadangan peribadi (*Disyorkan Untuk Anda*) yang mengkaji tabiat tontonan anda:
     * **Padanan Genre (3.5x):** Menjejaki genre kegemaran (Action, Thriller, Korea, dll.).
     * **Padanan Rantau (2.5x):** Menyesuaikan pilihan negara/bahasa.
     * **Pengaruh Rating IMDb & Tajuk Terkini:** Mengutamakan cerita berkualiti tinggi dan rilisan 2025/2026.
     * **Penemuan Baharu:** Mengelakkan cerita yang sudah selesai ditonton daripada diulang tayang.

---

## 📲 Cara Pasang di Android TV / Telefon

### Pilihan A1: Pasang Edisi Android TV (`citeraloka4.0.8.apk`)
1. Buka aplikasi **Downloader** di Android TV / Google TV / Mi Box anda.
2. Masukkan URL muat turun:
   ```text
   https://github.com/syaqirselamanya/lk21-tv-app/releases/download/latest/citeraloka4.0.8.apk
   ```

### Pilihan A2: Pasang Edisi Telefon Pintar — UI Portrait Netflix Mobile (`citeraloka-phone1.1.9.apk`)
1. Buka pelayar web di telefon pintar Android anda dan muat turun fail APK khas telefon:
   ```text
   https://github.com/syaqirselamanya/lk21-tv-app/releases/download/latest/citeraloka-phone1.1.9.apk
   ```
2. Pasang dan nikmati UI menegak (*Portrait*) lengkap dengan *Bottom Navigation*, Grid 3 Kolum, dan Pemain Video *Auto-Landscape* skrin penuh.

### Pilihan B: Pasang Melalui Cloudstream
1. Buka aplikasi **Cloudstream** di TV atau telefon anda.
2. Pergi ke **Settings > Extensions > Add Repository**.
3. Masukkan URL:
   ```text
   https://raw.githubusercontent.com/syaqirselamanya/lk21-tv-app/builds/repo.json
   ```
