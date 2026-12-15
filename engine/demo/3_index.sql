-- Demo razina 4: HASH i BTREE indeks, .plan s IndexScan i IndexNestedLoopJoin, isti rezultati kao bez indeksa.
CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);
CREATE TABLE cities (id INTEGER, name TEXT);
CREATE TABLE orders (id INTEGER, user_id INTEGER, total INTEGER);
INSERT INTO users  VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);
INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka');
INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5);

-- bez indeksa
SELECT * FROM users WHERE id = 1000;
SELECT * FROM users WHERE age BETWEEN 25 AND 35;
SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id;

-- s indeksima: isti rezultati
CREATE INDEX idx_users_id ON users(id) USING HASH;
CREATE INDEX idx_users_age ON users(age) USING BTREE;
CREATE INDEX idx_cities_id ON cities(id) USING HASH;
.plan SELECT * FROM users WHERE id = 1000;
SELECT * FROM users WHERE id = 1000;
.plan SELECT * FROM users WHERE age BETWEEN 25 AND 35;
SELECT * FROM users WHERE age BETWEEN 25 AND 35;
.plan SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id;
SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id;
