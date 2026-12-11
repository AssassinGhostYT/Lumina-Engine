package com.lumina.engine.runtime.d3;

public final class WeaponComponent {
    public int magazineSize = 30;
    public int reserveAmmo = 90;
    public int currentAmo = -1;
    public boolean isReloading = false;
    public float reloadTimeLeft = 0f;
    public int weaponIndex = 0;

    public void start() {
        if (currentAmo < 0) currentAmo = magazineSize;
        isReloading = false;
        reloadTimeLeft = 0f;
    }

    public boolean shoot() {
        if (isReloading) return false;
        if (currentAmo <= 0) return false;
        currentAmo--;
        return true;
    }

    public boolean reload() {
        if (isReloading) return false;
        if (reserveAmmo <= 0) return false;
        isReloading = true;
        reloadTimeLeft = 2.0f;
        return true;
    }

    public void update(float delta) {
        if (isReloading) {
            reloadTimeLeft -= delta;
            if (reloadTimeLeft <= 0f) {
                finishReload();
            }
        }
    }

    private void finishReload() {
        int space = magazineSize - currentAmo;
        if (reserveAmmo >= space) {
            currentAmo = magazineSize;
            reserveAmmo -= space;
        } else {
            currentAmo += reserveAmmo;
            reserveAmmo = 0;
        }
        isReloading = false;
        reloadTimeLeft = 0f;
    }
}
