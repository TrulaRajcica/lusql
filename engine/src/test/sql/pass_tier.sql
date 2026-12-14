-- Golden skripta razine Pass (spec 12).
-- (A) catalog / DDL metadata
CREATE TABLE t (a INTEGER, b TEXT);
INSERT INTO t VALUES (1, 'x');
ALTER TABLE t ADD COLUMN c BOOLEAN;
SELECT * FROM t;
CREATE TABLE t (a INTEGER);
DROP TABLE nope;
DROP TABLE IF EXISTS nope;
CREATE TABLE t2 (a INTEGER, a TEXT);
CREATE TABLE t3 (a FOO);
DROP TABLE t;
SELECT * FROM t;

-- (B) zajednicka fikstura
CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);
CREATE TABLE cities (id INTEGER, name TEXT);
CREATE TABLE orders (id INTEGER, user_id INTEGER, total INTEGER);

INSERT INTO users  VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);
INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka');
INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5);

-- (C) SELECT varijacije nad netaknutom fiksturom
SELECT name, age FROM users WHERE age > 30;
SELECT * FROM users;
SELECT age, name FROM users;

-- usporedbe nad INTEGER
SELECT name FROM users WHERE age = 30;
SELECT name FROM users WHERE age <> 30;
SELECT name FROM users WHERE age < 40;
SELECT name FROM users WHERE age <= 40;
SELECT name FROM users WHERE age >= 40;

-- usporedbe nad TEXT
SELECT id FROM users WHERE name = 'Ada';
SELECT id FROM users WHERE name <> 'Ada';
SELECT id FROM users WHERE name < 'Cy';
SELECT id FROM users WHERE name <= 'Cy';
SELECT id FROM users WHERE name > 'Cy';
SELECT id FROM users WHERE name >= 'Cy';

-- NULL i logika
SELECT name FROM users WHERE age IS NULL;
SELECT name FROM users WHERE age > 20 AND city_id = 10;
SELECT name FROM users WHERE age = 40 OR age = 30 AND city_id = 10;
SELECT name FROM users WHERE (age = 40 OR age = 30) AND city_id = 10;
SELECT name FROM users WHERE age > 'hi';
SELECT * FROM users WHERE id = 999;
SELECT name FROM users WHERE id = 1000;

-- (D) DML varijacije
INSERT INTO users VALUES (4,'Dee',22,20);
UPDATE users SET age = 23 WHERE id = 4;
SELECT age FROM users WHERE id = 4;
DELETE FROM users WHERE id = 4;
UPDATE users SET age = 31 WHERE id = 999;
UPDATE users SET age = 30 WHERE id = 1000;
UPDATE users SET age = 'x' WHERE id = 1;
SELECT age FROM users WHERE id = 1;
INSERT INTO users VALUES (2,'x',NULL,10);
SELECT * FROM users WHERE name = 'x';
INSERT INTO users (id, name) VALUES (5, 'Eve');
SELECT * FROM users WHERE id = 5;
INSERT INTO users VALUES (6,'Fay',25,10),(7,'Gus','old',10);
SELECT name FROM users WHERE id = 6 OR id = 7;
DELETE FROM orders;
SELECT * FROM orders;
