package com.example.demo;

import java.util.ArrayList;
import java.util.List;

/**
 * 示例：一个简单的任务管理器
 * 试试语法高亮、大纲（左侧大纲）和查找替换。
 */
public class Main {
    private static final int MAX_TASKS = 99;

    public static void main(String[] args) {
        TaskList list = new TaskList();
        list.add("阅读 README.md");
        list.add("打开 hello.cpp 看看 C++ 高亮");
        list.add("在终端里执行 ls -la");
        list.printAll();
    }

    static class Task {
        final String title;
        boolean done;

        Task(String title) {
            this.title = title;
        }

        @Override
        public String toString() {
            return (done ? "[x] " : "[ ] ") + title;
        }
    }

    static class TaskList {
        private final List<Task> tasks = new ArrayList<>();

        void add(String title) {
            if (tasks.size() >= MAX_TASKS) {
                throw new IllegalStateException("任务太多了");
            }
            tasks.add(new Task(title));
        }

        void printAll() {
            for (int i = 0; i < tasks.size(); i++) {
                System.out.println((i + 1) + ". " + tasks.get(i));
            }
        }
    }
}
