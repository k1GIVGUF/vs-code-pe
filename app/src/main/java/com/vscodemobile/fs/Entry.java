package com.vscodemobile.fs;

/** 工作区里的一个文件或目录 */
public final class Entry {
    public final String id;
    public final String name;
    public final boolean dir;
    public final long size;

    public Entry(String id, String name, boolean dir, long size) {
        this.id = id;
        this.name = name;
        this.dir = dir;
        this.size = size;
    }
}
