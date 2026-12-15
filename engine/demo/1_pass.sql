-- Demo razina Pass: svih 7 naredbi, trovrijednosna logika, greske nakon kojih se nastavlja.
CREATE TABLE t (a INTEGER, b TEXT);
INSERT INTO t VALUES (1, 'x');
ALTER TABLE t ADD COLUMN c BOOLEAN;
SELECT * FROM t;
CREATE TABLE t (a INTEGER);
CREATE TABLE t3 (a FOO);
DROP TABLE t;
SELECT * FROM t;

CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);
CREATE TABLE cities (id INTEGER, name TEXT);
CREATE TABLE orders (id INTEGER, user_id INTEGER, total INTEGER);
INSERT INTO users  VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);
INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka');
INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5);

SELECT * FROM users;
SELECT name FROM users WHERE age = NULL;
SELECT name FROM users WHERE age IS NULL;
SELECT name FROM users WHERE age > 'hi';
UPDATE users SET age = 31 WHERE id = 1;
UPDATE users SET age = 'x' WHERE id = 1;
SELECT age FROM users WHERE id = 1;
DELETE FROM users WHERE id = 1000;
SELECT name FROM users WHERE id = 1000;
SELECT * FROM users;
