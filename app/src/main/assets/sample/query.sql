-- 示例：SQLite 3（使用内置 sqlite3：sqlite3 :memory: < query.sql）
CREATE TABLE languages (
  id INTEGER PRIMARY KEY,
  name TEXT NOT NULL,
  compiler TEXT NOT NULL
);

INSERT INTO languages (name, compiler) VALUES
  ('C / C++', 'Clang 21'),
  ('Java', 'OpenJDK 21'),
  ('Kotlin', 'kotlinc'),
  ('Python', 'Python 3'),
  ('JavaScript', 'Node.js'),
  ('Go', 'go'),
  ('Rust', 'rustc'),
  ('Ruby', 'ruby'),
  ('PHP', 'php'),
  ('Lua', 'Lua 5.4');

SELECT id, name, compiler FROM languages ORDER BY id;
