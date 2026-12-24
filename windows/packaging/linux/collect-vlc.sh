#!/bin/bash
# Copie libVLC (celui de la machine qui construit, en CI Ubuntu 22.04) et ses dépendances dans
# <sortie>/ : libvlc.so et libvlccore.so à la racine (vlcj ne retient qu'un dossier qui contient
# les deux), plugins/ et lib/ pour les dépendances.
# Ce que toute distribution de bureau fournit (glibc, pilotes graphiques, son, polices, X11,
# Wayland, TLS) n'est pas copié : la version du système est plus récente et adaptée à la machine.
set -euo pipefail
out=$1
src=${VLC_LIB_DIR:-/usr/lib/x86_64-linux-gnu}
rm -rf "$out"; mkdir -p "$out/lib" "$out/plugins"
cp -L "$src/libvlc.so.5" "$out/libvlc.so"; cp -L "$src/libvlc.so.5" "$out/libvlc.so.5"
cp -L "$src/libvlccore.so.9" "$out/libvlccore.so.9"; cp -L "$src/libvlccore.so.9" "$out/libvlccore.so"
# Mêmes coupes que sous Windows : seulement la lecture de flux.
dropped="gui visualization video_splitter control lua mux stream_out access_output services_discovery meta_engine keystore notify"
for dir in "$src"/vlc/plugins/*/; do
  name=$(basename "$dir"); case " $dropped " in *" $name "*) continue;; esac
  cp -r "$dir" "$out/plugins/$name"
done
for p in x264 x26410b x265 twolame shine vnc access_srt rdp screen dtv dcp dvdnav dvdread vcd cdda satip access_imem \
         aribcam xcb_screen v4l2 linsys_sdi linsys_hdsdi decklink jack oss sndio pulse_rtp chromecast upnp \
         smb dsm nfs sftp dc1394 dv1394 avc1394 vdr shm fluidsynth gstdecode svg svgdec zvbi aribsub caca aa \
         sdl_image kate libass qt skins2 vdpau_avcodec vdpau_chroma vdpau_deinterlace vdpau_adjust vdpau_sharpen vdpau_display \
         mtp udev xdg_screensaver dbus_screensaver mpris inhibit gnutls_plugin microdns avahi bonjour; do
  rm -f "$out"/plugins/*/lib${p}_plugin.so
done
# Le lecteur reçoit les images par rappel (vmem) : aucune autre sortie vidéo n'est utilisée.
find "$out/plugins/video_output" -name '*.so' ! -name 'libvmem_plugin.so' -delete
rm -rf "$out/plugins/vaapi" "$out/plugins/vdpau"
# Sortie audio : PulseAudio (aussi servi par PipeWire), ou ALSA sans serveur de son.
cp -L "$src"/vlc/libvlc_pulse.so.0 "$out/lib/" 2>/dev/null || true
# Bibliothèques laissées au système (liste inspirée de l'« excludelist » d'AppImage), toutes au même
# nom de version d'Ubuntu 22.04 à 26.04. Celles qui en changent (libxml2.so.2 → .so.16, ICU,
# libssh-gcrypt, libjpeg, libtiff…) sont copiées : sans libxml2.so.2, le décodeur vidéo (avcodec,
# via librsvg) ne se chargeait pas sur Ubuntu 26.04 et seul le son était lu.
keep_system='^(ld-linux|libc\.|libm\.|libdl\.|libpthread\.|librt\.|libresolv\.|libutil\.|libanl\.|libnsl\.|libstdc\+\+|libgcc_s|libatomic|libgomp|libz\.|libexpat|libglib-2|libgobject-2|libgio-2|libgmodule-2|libgthread-2|libdbus-1|libsystemd|libudev|libselinux|libapparmor|libmount|libblkid|libuuid|libpcre|libffi|libX|libxcb|libxkb|libwayland|libGL|libEGL|libOpenGL|libOpenCL|libgbm|libdrm|libva|libvdpau|libvulkan|libasound|libpulse|libasyncns|libjack|libsndfile|libfontconfig|libfreetype|libharfbuzz|libfribidi|libgraphite2|libpng16|libbz2|liblzma|libzstd|liblz4|libbrotli|libgnutls|libnettle|libhogweed|libgmp|libp11-kit|libtasn1|libidn2|libunistring|libgcrypt|libgpg-error|libcap|libkrb5|libgssapi|libk5crypto|libcom_err|libkeyutils|libssl|libcrypto|libsqlite3|libmd\.|libbsd|libelf|libnuma|libtinfo|libncurses|libacl|libattr|libarchive|libcairo|libpango|libgdk_pixbuf|libpixman|libdatrie|libthai|libgpm|libnghttp|libcurl|libpsl|libldap|liblber|libsasl2|libwind|libheimbase|libhx509|libroken|libasn1|libgssapi|libhcrypto)'
declare -A seen
copy_deps() {
  ldd "$1" 2>/dev/null | awk '/=> \//{print $1, $3}' | while read -r so path; do
    [[ $so =~ $keep_system ]] && continue
    [ -e "$out/lib/$so" ] && continue
    cp -L "$path" "$out/lib/$so"; copy_deps "$path"
  done
}
copy_deps "$out/libvlc.so"; copy_deps "$out/libvlccore.so.9"
for f in "$out"/lib/libvlc_*.so.0; do [ -e "$f" ] && copy_deps "$f" || true; done
find "$out/plugins" -name '*.so' | while read -r f; do copy_deps "$f"; done
# Plugins dont une dépendance manque (ni copiée, ni sur cette machine) : retirés.
find "$out/plugins" -name '*.so' | while read -r f; do
  LD_LIBRARY_PATH="$out:$out/lib" ldd "$f" 2>/dev/null | grep -q "not found" && rm -f "$f" || true
done
find "$out/plugins" -type d -empty -delete
# Symboles de débogage retirés avant le cache, qui note la taille et la date de chaque plugin.
strip --strip-unneeded "$out"/*.so* "$out"/lib/*.so* 2>/dev/null || true
find "$out/plugins" -name '*.so' -exec strip --strip-unneeded {} + 2>/dev/null || true
# Cache des modules (plugins.dat) : sans lui, libVLC les relit tous à chaque lancement.
LD_LIBRARY_PATH="$out/lib:$out" "$src/vlc/vlc-cache-gen" "$out/plugins"
[ -s "$out/plugins/plugins.dat" ]
echo "libVLC $(du -sh "$out" | cut -f1) : $(ls "$out/lib" | wc -l) bibliothèques, $(find "$out/plugins" -name '*.so' | wc -l) plugins"
