package com.example.tugassensor;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.location.LocationListenerCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;

import android.util.Log;

import org.osmdroid.api.IMapController;
import org.osmdroid.config.Configuration;
import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.tileprovider.tilesource.XYTileSource;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MapsActivity extends AppCompatActivity {

    // ===== Konstanta =====
    private static final double ZOOM_DEFAULT = 17.0;
    // Lokasi default (Monas, Jakarta) jika lokasi belum didapat
    private static final double LAT_DEFAULT = -6.175392;
    private static final double LON_DEFAULT = 106.827153;

    // Sumber ubin resmi OpenStreetMap (server OSM France):
    // 100% data OpenStreetMap, gratis, tanpa API key, dan tidak memblokir koneksi dari aplikasi Android.
    public static final OnlineTileSourceBase TILE_SOURCE_OSM = new XYTileSource(
            "OpenStreetMapFR",
            0, 19, 256, ".png",
            new String[]{
                    "https://a.tile.openstreetmap.fr/osmfr/",
                    "https://b.tile.openstreetmap.fr/osmfr/",
                    "https://c.tile.openstreetmap.fr/osmfr/"
            },
            "© OpenStreetMap contributors"
    );

    // ===== Map & Lokasi =====
    private MapView mapView;
    private IMapController mapController;
    private MyLocationNewOverlay myLocationOverlay;

    private LocationManager locationManager;
    private final LocationListenerCompat pendengarLokasi = this::onLokasiDiterima;
    private Location lokasiSaya;
    private boolean sedangMencariLokasi = false;

    // Marker pin yang dipasang pengguna
    private Marker markerPin;

    // ===== Views =====
    private FloatingActionButton fabLokasi;
    private FloatingActionButton fabPin;
    private FloatingActionButton fabHapusPin;
    private TextView tvKoordinat;
    private View containerKoordinat;

    // ===== Permission Launcher =====
    private final ActivityResultLauncher<String[]> izinLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), hasil -> {
                boolean fineGranted = Boolean.TRUE.equals(
                        hasil.get(Manifest.permission.ACCESS_FINE_LOCATION));
                boolean coarseGranted = Boolean.TRUE.equals(
                        hasil.get(Manifest.permission.ACCESS_COARSE_LOCATION));
                if (fineGranted || coarseGranted) {
                    aktifkanFiturLokasi();
                } else {
                    Snackbar.make(fabLokasi,
                            getString(R.string.izin_lokasi_ditolak),
                            Snackbar.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 1. Load konfigurasi DULU agar nilai default tidak keliru
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid_v2", MODE_PRIVATE));
        Configuration.getInstance().setUserAgentValue(
                "TugasSensorApp/2.0 (Android; archer.project.sensor@gmail.com)");

        // 2. Set path ke penyimpanan internal aplikasi (tidak butuh izin WRITE_EXTERNAL_STORAGE)
        File osmdroidBase = new File(getFilesDir(), "osmdroid");
        File osmdroidTile = new File(osmdroidBase, "tiles");
        osmdroidTile.mkdirs(); // pastikan folder ada sebelum osmdroid memakainya
        Configuration.getInstance().setOsmdroidBasePath(osmdroidBase);
        Configuration.getInstance().setOsmdroidTileCache(osmdroidTile);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_maps);

        fabLokasi = findViewById(R.id.fabLokasi);
        fabPin = findViewById(R.id.fabPin);
        fabHapusPin = findViewById(R.id.fabHapusPin);
        tvKoordinat = findViewById(R.id.tvKoordinat);
        containerKoordinat = findViewById(R.id.containerKoordinat);

        View fabContainer = findViewById(R.id.fabContainer);
        ViewCompat.setOnApplyWindowInsetsListener(fabContainer, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        // Inisialisasi OpenStreetMap
        mapView = findViewById(R.id.map);
        mapView.setTileSource(TILE_SOURCE_OSM);
        Log.d("TILECHECK", "source = " + mapView.getTileProvider().getTileSource().name());
        mapView.setMultiTouchControls(true);
        mapView.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.ALWAYS);

        mapController = mapView.getController();
        mapController.setZoom(ZOOM_DEFAULT);
        mapController.setCenter(new GeoPoint(LAT_DEFAULT, LON_DEFAULT));

        // Listener tap & long-press pada peta untuk menaruh / memindah pin
        MapEventsOverlay mapEventsOverlay = new MapEventsOverlay(new MapEventsReceiver() {
            @Override
            public boolean singleTapConfirmedHelper(GeoPoint p) {
                if (markerPin != null) {
                    pindahkanPin(p);
                    return true;
                }
                return false;
            }

            @Override
            public boolean longPressHelper(GeoPoint p) {
                pindahkanPin(p);
                return true;
            }
        });
        mapView.getOverlays().add(0, mapEventsOverlay);

        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);

        fabLokasi.setOnClickListener(v -> fokusKeLokasi());
        fabPin.setOnClickListener(v -> pasangPinDiLokasiSaya());
        fabHapusPin.setOnClickListener(v -> hapusPin());

        periksaIzinLalu(this::aktifkanFiturLokasi);
    }

    @Override
    protected void onResume() {
        super.onResume();
        mapView.onResume();
        if (punyaIzinLokasi()) {
            mulaiCariLokasi();
            if (myLocationOverlay != null) {
                myLocationOverlay.enableMyLocation();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        mapView.onPause();
        berhentiCariLokasi();
        if (myLocationOverlay != null) {
            myLocationOverlay.disableMyLocation();
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }

    // ===== Izin & Lokasi =====

    private boolean punyaIzinLokasi() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void periksaIzinLalu(Runnable aksi) {
        if (punyaIzinLokasi()) {
            aksi.run();
        } else {
            izinLauncher.launch(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            });
        }
    }

    @SuppressLint("MissingPermission")
    private void aktifkanFiturLokasi() {
        // Overlay lingkaran / dot posisi pengguna di peta
        if (myLocationOverlay == null) {
            myLocationOverlay = new MyLocationNewOverlay(new GpsMyLocationProvider(this), mapView);
            myLocationOverlay.enableMyLocation();
            mapView.getOverlays().add(myLocationOverlay);
        } else {
            myLocationOverlay.enableMyLocation();
        }

        mulaiCariLokasi();

        // Cek lokasi terakhir yang tersimpan untuk fokus awal
        if (locationManager != null) {
            List<String> providers = locationManager.getProviders(true);
            Location bestLocation = null;
            for (String provider : providers) {
                Location l = locationManager.getLastKnownLocation(provider);
                if (l != null && (bestLocation == null || l.getTime() > bestLocation.getTime())) {
                    bestLocation = l;
                }
            }
            if (bestLocation != null) {
                lokasiSaya = bestLocation;
                GeoPoint point = new GeoPoint(bestLocation.getLatitude(), bestLocation.getLongitude());
                mapController.animateTo(point, ZOOM_DEFAULT, 1000L);
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void mulaiCariLokasi() {
        if (locationManager == null || sedangMencariLokasi) return;

        List<String> providers = new ArrayList<>(locationManager.getProviders(true));
        providers.remove(LocationManager.PASSIVE_PROVIDER);
        if (providers.isEmpty()) return;

        for (String provider : providers) {
            locationManager.requestLocationUpdates(provider, 2000L, 1.0f, pendengarLokasi, Looper.getMainLooper());
        }
        sedangMencariLokasi = true;
    }

    private void berhentiCariLokasi() {
        if (sedangMencariLokasi && locationManager != null) {
            locationManager.removeUpdates(pendengarLokasi);
            sedangMencariLokasi = false;
        }
    }

    private void onLokasiDiterima(@NonNull Location lokasi) {
        lokasiSaya = lokasi;
    }

    // ===== Aksi FAB =====

    /** Fokus dan pusatkan kamera ke lokasi saya */
    private void fokusKeLokasi() {
        if (lokasiSaya != null) {
            GeoPoint point = new GeoPoint(lokasiSaya.getLatitude(), lokasiSaya.getLongitude());
            mapController.animateTo(point, ZOOM_DEFAULT, 1000L);
        } else if (myLocationOverlay != null && myLocationOverlay.getMyLocation() != null) {
            mapController.animateTo(myLocationOverlay.getMyLocation(), ZOOM_DEFAULT, 1000L);
        } else {
            periksaIzinLalu(() -> {
                Toast.makeText(this, R.string.menunggu_gps, Toast.LENGTH_SHORT).show();
                mulaiCariLokasi();
            });
        }
    }

    /** Pasang pin di lokasi saya saat ini */
    private void pasangPinDiLokasiSaya() {
        if (lokasiSaya != null) {
            GeoPoint point = new GeoPoint(lokasiSaya.getLatitude(), lokasiSaya.getLongitude());
            pindahkanPin(point);
            mapController.animateTo(point, ZOOM_DEFAULT, 1000L);
        } else if (myLocationOverlay != null && myLocationOverlay.getMyLocation() != null) {
            GeoPoint point = myLocationOverlay.getMyLocation();
            pindahkanPin(point);
            mapController.animateTo(point, ZOOM_DEFAULT, 1000L);
        } else {
            Toast.makeText(this, R.string.menunggu_gps, Toast.LENGTH_SHORT).show();
            periksaIzinLalu(this::mulaiCariLokasi);
        }
    }

    /** Pasang atau pindahkan pin ke koordinat tertentu */
    private void pindahkanPin(GeoPoint titik) {
        if (markerPin == null) {
            markerPin = new Marker(mapView);
            markerPin.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            markerPin.setTitle(getString(R.string.label_lokasi_saya));
            markerPin.setDraggable(true);
            markerPin.setOnMarkerDragListener(new Marker.OnMarkerDragListener() {
                @Override
                public void onMarkerDrag(Marker marker) {
                    tampilkanKoordinat(marker.getPosition());
                }

                @Override
                public void onMarkerDragEnd(Marker marker) {
                    tampilkanKoordinat(marker.getPosition());
                    marker.setSnippet(formatKoordinat(marker.getPosition()));
                    marker.showInfoWindow();
                }

                @Override
                public void onMarkerDragStart(Marker marker) {}
            });
            mapView.getOverlays().add(markerPin);
            fabHapusPin.setVisibility(View.VISIBLE);
        }

        markerPin.setPosition(titik);
        markerPin.setSnippet(formatKoordinat(titik));
        markerPin.showInfoWindow();
        tampilkanKoordinat(titik);
        mapView.invalidate();
    }

    /** Hapus pin dari peta */
    private void hapusPin() {
        if (markerPin != null) {
            mapView.getOverlays().remove(markerPin);
            markerPin = null;
        }
        fabHapusPin.setVisibility(View.GONE);
        containerKoordinat.setVisibility(View.GONE);
        mapView.invalidate();
    }

    // ===== Helper =====

    private void tampilkanKoordinat(GeoPoint titik) {
        tvKoordinat.setText(formatKoordinat(titik));
        containerKoordinat.setVisibility(View.VISIBLE);
    }

    private String formatKoordinat(GeoPoint titik) {
        return String.format(Locale.getDefault(),
                "%.6f, %.6f", titik.getLatitude(), titik.getLongitude());
    }
}
