package com.lumina.engine.runtime.d3;

/**
 * Componente que lleva la cuenta del estado del arma: munición actual,
 * munición reserva, tamaño del cargador y estado de recarga.
 *
 * Se adjunta a un Object3D (generalmente un arms o un nodo de personaje)
 * y se usa en el Game Loop para disparar, recargar y cambiar de arma.
 */
public final class WeaponComponent {
    // --- Configuración del arma ---
    /** Tamaño máximo del cargador (balas por recarga). */
    public int magazineSize = 30;
    /** Munición total en reserva (fuera del cargador). */
    public int reserveAmmo = 90;

    // --- Estado actual ---
    /** Munición actual dentro del cargador. */
    public int currentAmo = -1; // -1 significa que aún no se inicializa
    /** El arma está recargándose ahora. */
    public boolean isReloading = false;
    /** Tiempo restante de la recarga (en frames o ms, según el loop). */
    public float reloadTimeLeft = 0f;
    /** Índice del arma actual en una posible lista de cambio de arma. */
    public int weaponIndex = 0;

    // --- Eventos / callbacks (opcional: el usuario puede setear estos) ---
    /** Llamado cuando el arma dispara un tiro exitoso. */
    public java.util.function.Consumer<Integer> onShot;
    /** Llamado cuando la recarga empieza. */
    public java.util.function.Runnable onReloadStart;
    /** Llamado cuando la recarga termina. */
    public java.util.function.Runnable onReloadFinish;
    /** Llamado cuando la munición reserva cambia. */
    public java.util.function.Consumer<Integer> onReserveAmmoChange;

    public WeaponComponent() {
        // currentAmo se inicializa en start() o cuando se establece magazineSize
    }

    /** Reinicia el componente para un nuevo nivel o arma. Llama una vez al empezar. */
    public void start() {
        if (currentAmo < 0) currentAmo = magazineSize;
        isReloading = false;
        reloadTimeLeft = 0f;
    }

    /** Dispara un balón si hay munición. Devuelve true si hubo disparo. */
    public boolean shoot() {
        if (isReloading) return false;
        if (currentAmo <= 0) return false;
        currentAmo--;
        if (onShot != null) onShot.accept(currentAmo);
        return true;
    }

    /** Inicia la recarga. Retorna true si la recarga comenzó (no si ya estaba recargando). */
    public boolean reload() {
        if (isReloading) return false;
        if (reserveAmmo <= 0) return false;
        isReloading = true;
        reloadTimeLeft = 2.0f; // 2 segundos de recarga (ajustable)
        if (onReloadStart != null) onReloadStart.run();
        return true;
    }

    /** Actualiza el componente cada frame. Debe llamarse desde el render loop. */
    public void update(float delta) {
        if (isReloading) {
            reloadTimeLeft -= delta;
            if (reloadTimeLeft <= 0f) {
                finishReload();
            }
        }
    }

    private void finishReload() {
        // Llenar el cargador con lo que haya de reserva
        int space = magazineSize - currentAmmo;
        if (reserveAmmo >= space) {
            currentAmmo = magazineSize;
            reserveAmmo -= space;
        } else {
            currentAmmo += reserveAmmo;
            reserveAmmo = 0;
        }
        isReloading = false;
        reloadTimeLeft = 0f;
        if (onReloadFinish != null) onReloadFinish.run();
        if (onReserveAmmoChange != null) onReserveAmmoChange.accept(reserveAmmo);
    }

    /** Establece el índice del arma y notifica el cambio. */
    public void setWeaponIndex(int idx) {
        this.weaponIndex = idx;
        if (onReserveAmmoChange != null) onReserveAmmoChange.accept(reserveAmmo);
    }
}
