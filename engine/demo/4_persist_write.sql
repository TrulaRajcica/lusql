-- Demo razina 5, 1. proces: tablica, redovi (id 1000 i NULL), BTREE indeks.
CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);
INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);
CREATE INDEX idx_users_id ON users(id) USING BTREE;
SELECT * FROM users;
