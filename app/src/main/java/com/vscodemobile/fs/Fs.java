package com.vscodemobile.fs;

import java.util.List;

/** 文件系统抽象：本地私有目录（C++ 读写）与 SAF 外部目录两种实现 */
public interface Fs {
    String name();

    String rootId();

    List<Entry> list(String dirId);

    /** 读取为 UTF-8 文本；失败返回 null */
    String read(String id);

    boolean write(String id, String text);

    Entry create(String parentId, String name, boolean dir);

    boolean delete(String id);

    Entry rename(String id, String newName);

    /** 本地绝对路径；SAF 返回 null */
    String pathOf(String id);

    boolean isLocal();
}
