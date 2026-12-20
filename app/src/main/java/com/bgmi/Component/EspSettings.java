package com.bgmi.Component;

public final class EspSettings {

    // ESP
    private boolean isLine = true;
    private boolean isHealth = true;
    private boolean isName = true;
    private boolean isBox = true;
    private boolean isDistance;          // ✅ ADDED
    private boolean isSkeleton = true;
    private boolean isVehicles = true;
    private boolean isItems = true;
    private boolean isEnemyWeapon = true;
    private boolean isEnemyCount = true;
    private boolean isGrenade = true;

    // Aim
    private boolean isLegitTrack = true;
    private boolean isAimbot;
    private boolean isIgnoreBot;
    private boolean isIgnoreKnocked;
    private boolean isAimDistanceConfirmed;
    private boolean isAimHitConfirmed;
    private int aimDistance = 120;
    private int aimHit = 33;

    // Memory
    private boolean isTimeLimit;
    private boolean isTimeLimitHidden;
    private boolean isIpadView;
    private boolean isIpadViewHidden;
    private boolean isCarFlash;
    private boolean is120Fps;
    private boolean isSmallCrosshair;
    private boolean isLessRecoil;
    private boolean isFastFire;
    private boolean isInstantHit;
    private int ipadViewRange = 120;

    // Misc
    private boolean isSoundEffectsEnabled = true;

    // -------- Default constructor --------
    public EspSettings() {}

    // -------- Copy --------
    public EspSettings copy() {
        EspSettings c = new EspSettings();
        c.isLine = this.isLine;
        c.isHealth = this.isHealth;
        c.isName = this.isName;
        c.isBox = this.isBox;
        c.isDistance = this.isDistance;             // ✅ ADDED
        c.isSkeleton = this.isSkeleton;
        c.isVehicles = this.isVehicles;
        c.isItems = this.isItems;
        c.isEnemyWeapon = this.isEnemyWeapon;
        c.isEnemyCount = this.isEnemyCount;
        c.isGrenade = this.isGrenade;

        c.isLegitTrack = this.isLegitTrack;
        c.isAimbot = this.isAimbot;
        c.isIgnoreBot = this.isIgnoreBot;
        c.isIgnoreKnocked = this.isIgnoreKnocked;
        c.isAimDistanceConfirmed = this.isAimDistanceConfirmed;
        c.isAimHitConfirmed = this.isAimHitConfirmed;
        c.aimDistance = this.aimDistance;
        c.aimHit = this.aimHit;

        c.isTimeLimit = this.isTimeLimit;
        c.isTimeLimitHidden = this.isTimeLimitHidden;
        c.isIpadView = this.isIpadView;
        c.isIpadViewHidden = this.isIpadViewHidden;
        c.isCarFlash = this.isCarFlash;
        c.is120Fps = this.is120Fps;
        c.isSmallCrosshair = this.isSmallCrosshair;
        c.isLessRecoil = this.isLessRecoil;
        c.isFastFire = this.isFastFire;
        c.isInstantHit = this.isInstantHit;
        c.ipadViewRange = this.ipadViewRange;

        c.isSoundEffectsEnabled = this.isSoundEffectsEnabled;
        return c;
    }

    // -------- ESP Getters/Setters --------
    public boolean isLine() { return isLine; }
    public void setLine(boolean v) { isLine = v; }

    public boolean isHealth() { return isHealth; }
    public void setHealth(boolean v) { isHealth = v; }

    public boolean isName() { return isName; }
    public void setName(boolean v) { isName = v; }

    public boolean isBox() { return isBox; }
    public void setBox(boolean v) { isBox = v; }

    public boolean isDistance() { return isDistance; }          // ✅ ADDED
    public void setDistance(boolean v) { isDistance = v; }      // ✅ ADDED

    public boolean isSkeleton() { return isSkeleton; }
    public void setSkeleton(boolean v) { isSkeleton = v; }

    public boolean isVehicles() { return isVehicles; }
    public void setVehicles(boolean v) { isVehicles = v; }

    public boolean isItems() { return isItems; }
    public void setItems(boolean v) { isItems = v; }

    public boolean isEnemyWeapon() { return isEnemyWeapon; }
    public void setEnemyWeapon(boolean v) { isEnemyWeapon = v; }

    public boolean isEnemyCount() { return isEnemyCount; }
    public void setEnemyCount(boolean v) { isEnemyCount = v; }

    public boolean isGrenade() { return isGrenade; }
    public void setGrenade(boolean v) { isGrenade = v; }

    // -------- Aim Getters/Setters --------
    public boolean isLegitTrack() { return isLegitTrack; }
    public void setLegitTrack(boolean v) { isLegitTrack = v; }

    public boolean isAimbot() { return isAimbot; }
    public void setAimbot(boolean v) { isAimbot = v; }

    public boolean isIgnoreBot() { return isIgnoreBot; }
    public void setIgnoreBot(boolean v) { isIgnoreBot = v; }

    public boolean isIgnoreKnocked() { return isIgnoreKnocked; }
    public void setIgnoreKnocked(boolean v) { isIgnoreKnocked = v; }

    public boolean isAimDistanceConfirmed() { return isAimDistanceConfirmed; }
    public void setAimDistanceConfirmed(boolean v) { isAimDistanceConfirmed = v; }

    public boolean isAimHitConfirmed() { return isAimHitConfirmed; }
    public void setAimHitConfirmed(boolean v) { isAimHitConfirmed = v; }

    public int getAimDistance() { return aimDistance; }
    public void setAimDistance(int v) { aimDistance = v; }

    public int getAimHit() { return aimHit; }
    public void setAimHit(int v) { aimHit = v; }

    // -------- Memory Getters/Setters --------
    public boolean isTimeLimit() { return isTimeLimit; }
    public void setTimeLimit(boolean v) { isTimeLimit = v; }

    public boolean isTimeLimitHidden() { return isTimeLimitHidden; }
    public void setTimeLimitHidden(boolean v) { isTimeLimitHidden = v; }

    public boolean isIpadView() { return isIpadView; }
    public void setIpadView(boolean v) { isIpadView = v; }

    public boolean isIpadViewHidden() { return isIpadViewHidden; }
    public void setIpadViewHidden(boolean v) { isIpadViewHidden = v; }

    public boolean isCarFlash() { return isCarFlash; }
    public void setCarFlash(boolean v) { isCarFlash = v; }

    public boolean is120Fps() { return is120Fps; }
    public void set120Fps(boolean v) { is120Fps = v; }

    public boolean isSmallCrosshair() { return isSmallCrosshair; }
    public void setSmallCrosshair(boolean v) { isSmallCrosshair = v; }

    public boolean isLessRecoil() { return isLessRecoil; }
    public void setLessRecoil(boolean v) { isLessRecoil = v; }

    public boolean isFastFire() { return isFastFire; }
    public void setFastFire(boolean v) { isFastFire = v; }

    public boolean isInstantHit() { return isInstantHit; }
    public void setInstantHit(boolean v) { isInstantHit = v; }

    public int getIpadViewRange() { return ipadViewRange; }
    public void setIpadViewRange(int v) { ipadViewRange = v; }

    // Backward-compat
    public int isIpadViewRange() { return ipadViewRange; }

    // -------- Misc --------
    public boolean isSoundEffectsEnabled() { return isSoundEffectsEnabled; }
    public void setSoundEffectsEnabled(boolean v) { isSoundEffectsEnabled = v; }
}