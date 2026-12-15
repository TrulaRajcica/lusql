-- Golden skripta razine 4 (spec 12): dvije implementacije indeksa i planer koji koristi indeks.
-- (A) zajednicka fikstura
CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);
CREATE TABLE cities (id INTEGER, name TEXT);
CREATE TABLE orders (id INTEGER, user_id INTEGER, total INTEGER);

INSERT INTO users  VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);
INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka');
INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5);

-- (B) indeksi: hash za jednakost, stablo za jednakost i raspon
CREATE INDEX idx_users_id ON users(id) USING HASH;
CREATE INDEX idx_users_age ON users(age) USING BTREE;

-- (C) dvije implementacije indeksa
SELECT * FROM users WHERE id = 1000;
.plan SELECT * FROM users WHERE id = 1000;
SELECT * FROM users WHERE age >= 30;
.plan SELECT * FROM users WHERE age >= 30;
SELECT * FROM users WHERE age = 30;
.plan SELECT * FROM users WHERE age = 30;
SELECT * FROM users WHERE age BETWEEN 20 AND 40;
.plan SELECT * FROM users WHERE age BETWEEN 20 AND 40;
SELECT * FROM users WHERE age > 30;
.plan SELECT * FROM users WHERE age > 30;
SELECT * FROM users WHERE age < 40;
.plan SELECT * FROM users WHERE age < 40;
SELECT * FROM users WHERE id > 2;
.plan SELECT * FROM users WHERE id > 2;

-- (D) planer koristi indeks samo kad moze
SELECT * FROM users WHERE name = 'Ada';
.plan SELECT * FROM users WHERE name = 'Ada';

-- (E) NULL se ne indeksira i ne pogadja jednakost
SELECT * FROM users WHERE age = NULL;
SELECT * FROM users WHERE id = NULL;
.plan SELECT * FROM users WHERE age = NULL;
SELECT * FROM users WHERE age IS NULL;

-- (F) sinkronizacija indeksa nakon mutacija
INSERT INTO users VALUES (4,'Dee',22,20);
SELECT * FROM users WHERE id = 4;
SELECT * FROM users WHERE age = 22;
UPDATE users SET age = 23 WHERE id = 4;
SELECT * FROM users WHERE age = 22;
SELECT * FROM users WHERE age = 23;
DELETE FROM users WHERE id = 4;
SELECT * FROM users WHERE id = 4;
SELECT * FROM users WHERE age = 23;
INSERT INTO users VALUES (4,'Dee',22,20);
SELECT * FROM users WHERE id = 4;

-- (G) greske kod CREATE INDEX
CREATE INDEX idx_x ON nosuch(id) USING HASH;
CREATE INDEX idx_x ON users(nosuch) USING HASH;
CREATE INDEX idx_users_id ON users(id) USING HASH;
CREATE INDEX idx_nouse ON users(id);
CREATE INDEX idx_gin ON users(id) USING GIN;

-- (H) join s indeksom na unutarnjoj strani
CREATE INDEX idx_cities_id ON cities(id) USING HASH;
.plan SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id;
SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id;

-- (I) ALTER TABLE ne ruši indeks
ALTER TABLE users ADD COLUMN c BOOLEAN;
SELECT * FROM users WHERE id = 1000;
.plan SELECT * FROM users WHERE id = 1000;

-- (J) DROP TABLE brise indekse, ime se oslobadja
DROP TABLE users;
CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);
INSERT INTO users VALUES (1,'New',99,10);
.plan SELECT * FROM users WHERE id = 1;
SELECT * FROM users WHERE id = 1;
CREATE INDEX idx_users_id ON users(id) USING HASH;
.plan SELECT * FROM users WHERE id = 1;
SELECT * FROM users WHERE id = 1;
