-- Demo razina 3: join dviju i triju tablica, NULL se ne spaja, dvosmislen stupac.
CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);
CREATE TABLE cities (id INTEGER, name TEXT);
CREATE TABLE orders (id INTEGER, user_id INTEGER, total INTEGER);
INSERT INTO users  VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);
INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka');
INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5);

SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id;
SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id WHERE u.id = 1000;
SELECT u.name, c.name, o.total FROM users u JOIN cities c ON u.city_id = c.id JOIN orders o ON o.user_id = u.id;
SELECT name FROM users JOIN cities ON city_id = cities.id;
