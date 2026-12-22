package com.xx.blbl.util;

import android.os.Process;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

/**
 * Simple disk cache for Serializable objects (restored from C5.c / ACache).
 */
public final class DiskCache {
    private static final Map<String, DiskCache> INSTANCES = new HashMap<>();
    private final File cacheDir;

    public static synchronized DiskCache get(File dir) {
        String key = dir.getAbsolutePath() + "_" + Process.myPid();
        DiskCache instance = INSTANCES.get(key);
        if (instance == null) {
            instance = new DiskCache(dir);
            INSTANCES.put(key, instance);
        }
        return instance;
    }

    public DiskCache(File dir) {
        if (!dir.exists() && !dir.mkdirs()) {
            throw new RuntimeException("can't make dirs in " + dir.getAbsolutePath());
        }
        this.cacheDir = dir;
    }

    private File fileFor(String key) {
        return new File(cacheDir, String.valueOf(key.hashCode()));
    }

    public void put(String key, Serializable value) {
        put(key, value, -1);
    }

    public void put(String key, Serializable value, int saveTimeSeconds) {
        File file = fileFor(key);
        long expireAt = saveTimeSeconds > 0 ? System.currentTimeMillis() + saveTimeSeconds * 1000L : -1L;
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeLong(expireAt);
            oos.writeObject(value);
            oos.flush();
            try (FileOutputStream fos = new FileOutputStream(file)) {
                fos.write(baos.toByteArray());
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public Object getAsObject(String key) {
        File file = fileFor(key);
        if (!file.exists()) {
            return null;
        }
        try (FileInputStream fis = new FileInputStream(file);
             ObjectInputStream ois = new ObjectInputStream(fis)) {
            long expireAt = ois.readLong();
            if (expireAt > 0 && System.currentTimeMillis() > expireAt) {
                file.delete();
                return null;
            }
            return ois.readObject();
        } catch (Exception e) {
            file.delete();
            return null;
        }
    }

    public boolean remove(String key) {
        return fileFor(key).delete();
    }

    public void clear() {
        File[] files = cacheDir.listFiles();
        if (files != null) {
            for (File f : files) {
                f.delete();
            }
        }
    }
}
