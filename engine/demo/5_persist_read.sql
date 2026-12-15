-- Demo razina 5, 2. proces nad istim direktorijem: podaci i indeks su preziveli.
SELECT * FROM users;
.plan SELECT * FROM users WHERE id = 1000;
SELECT * FROM users WHERE id = 1000;
INSERT INTO users VALUES (4,'Dee',22,20);
SELECT * FROM users WHERE id = 4;
