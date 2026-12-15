-- Golden skripta razine 3 (spec 12): single join i multi-table (N-way) join.
-- (A) zajednicka fikstura
CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);
CREATE TABLE cities (id INTEGER, name TEXT);
CREATE TABLE orders (id INTEGER, user_id INTEGER, total INTEGER);

INSERT INTO users  VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);
INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka');
INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5);

-- (B) single join
SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id;
SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id WHERE u.age > 20;
SELECT * FROM users u JOIN cities c ON u.city_id = c.id;
SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id WHERE u.id = 1000;
SELECT c.name FROM cities c JOIN users u ON c.id = u.city_id;
SELECT a.name, b.name FROM users a JOIN users b ON a.city_id = b.city_id;
SELECT name FROM users JOIN cities ON city_id = cities.id;
SELECT u.name, c.name FROM users u JOIN cities c ON u.id = c.id;
SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id WHERE c.name = 'Rijeka';
SELECT users.name, cities.name FROM users JOIN cities ON users.city_id = cities.id;

-- (C) multi-table join
SELECT u.name, c.name, o.total FROM users u JOIN cities c ON u.city_id = c.id JOIN orders o ON o.user_id = u.id;
SELECT u.name, c.name, o.total FROM orders o JOIN users u ON o.user_id = u.id JOIN cities c ON u.city_id = c.id;
SELECT u.name, c.name, o.total FROM cities c JOIN users u ON u.city_id = c.id JOIN orders o ON o.user_id = u.id;
SELECT u.name, c.name, o.total FROM users u JOIN orders o ON o.user_id = u.id JOIN cities c ON c.id = u.city_id;
SELECT u.name, c.name, o.total FROM users u JOIN cities c ON u.city_id = c.id JOIN orders o ON o.user_id = u.id WHERE c.name = 'Zagreb' AND o.total > 20;
SELECT u.name, o.total FROM users u JOIN orders o ON o.user_id = u.id JOIN cities c ON u.city_id = c.id WHERE o.id = 4;
SELECT u.name, o.id FROM users u JOIN cities c ON u.city_id = c.id JOIN orders o ON o.user_id = u.id WHERE u.name = 'Ada';

-- (D) greske
SELECT x.name FROM users u JOIN cities c ON u.city_id = c.id;
SELECT u.name FROM users u JOIN cities u ON u.city_id = u.id;
SELECT * FROM users u LEFT JOIN cities c ON u.city_id = c.id;
