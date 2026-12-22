// app.js — 一个极简的待办应用（JavaScript 示例）
const state = {
  todos: [
    { id: 1, text: "学习 VS Code 手机版", done: false },
    { id: 2, text: "写一个 C++ 引擎", done: true },
  ],
  filter: "all",
};

function addTodo(text) {
  if (!text || !text.trim()) return null;
  const todo = { id: Date.now(), text: text.trim(), done: false };
  state.todos.push(todo);
  render();
  return todo;
}

function toggleTodo(id) {
  const todo = state.todos.find((t) => t.id === id);
  if (!todo) return;
  todo.done = !todo.done;
  render();
}

function visibleTodos() {
  if (state.filter === "active") return state.todos.filter((t) => !t.done);
  if (state.filter === "done") return state.todos.filter((t) => t.done);
  return state.todos;
}

function render() {
  const list = document.querySelector("#todo-list");
  if (!list) return;
  list.innerHTML = visibleTodos()
    .map((t) => `<li class="${t.done ? "done" : ""}">${t.text}</li>`)
    .join("");
}

document.addEventListener("DOMContentLoaded", () => {
  render();
  console.log("app ready:", state.todos.length, "todos");
});
