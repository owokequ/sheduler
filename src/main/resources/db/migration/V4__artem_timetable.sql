CREATE TABLE timetable_owner (
    user_id INTEGER PRIMARY KEY,
    display_name TEXT NOT NULL
);

CREATE TABLE timetable_access (
    user_id INTEGER PRIMARY KEY,
    owner_user_id INTEGER NOT NULL REFERENCES timetable_owner(user_id)
);

INSERT INTO timetable_owner (user_id, display_name) VALUES (5431058240, 'Артём');
INSERT INTO timetable_access (user_id, owner_user_id) VALUES (5431058240, 5431058240);

ALTER TABLE lesson ADD COLUMN owner_user_id INTEGER NOT NULL DEFAULT 5431058240;
ALTER TABLE lesson ADD COLUMN first_week INTEGER NOT NULL DEFAULT 1 CHECK (first_week BETWEEN 1 AND 18);
ALTER TABLE lesson ADD COLUMN last_week INTEGER NOT NULL DEFAULT 18 CHECK (last_week BETWEEN 1 AND 18);
ALTER TABLE lesson ADD COLUMN parity TEXT NOT NULL DEFAULT 'EVERY'
    CHECK (parity IN ('EVERY', 'ODD', 'EVEN'));

CREATE INDEX lesson_owner_day ON lesson(owner_user_id, day_of_week, start_time);

INSERT INTO timetable_config (id, anchor_monday, anchor_week_type)
VALUES (1, '2026-08-31', 'NUMERATOR')
ON CONFLICT(id) DO UPDATE SET
    anchor_monday = excluded.anchor_monday,
    anchor_week_type = excluded.anchor_week_type;

-- Лабораторные на два академических часа хранятся одним непрерывным блоком.
-- Пары первой подгруппы по английскому исключены: Артём во второй.
INSERT INTO lesson (owner_user_id, day_of_week, week_type, start_time, end_time,
                    subject, room, first_week, last_week, parity) VALUES
  (5431058240, 1, 'EVERY', '08:30', '10:00', 'Экономика (лекция), Вахитова Т. М.', '112', 2, 10, 'EVERY'),
  (5431058240, 1, 'EVERY', '13:50', '15:20', 'Теория колебаний и волн (лекция), Насыров И. А.', '110', 2, 18, 'EVERY'),
  (5431058240, 1, 'EVERY', '15:50', '19:00', 'Теория колебаний и волн (лабораторная), Васильева М. А.', '122', 12, 18, 'EVERY'),

  (5431058240, 2, 'EVERY', '08:30', '11:40', 'Сети и системы передачи информации (лабораторная), Быстрин М. С.', '1201', 1, 16, 'ODD'),
  (5431058240, 2, 'EVERY', '08:30', '11:40', 'ОРЭ (лабораторная), Марамзин В. М.', '1206', 1, 16, 'EVEN'),
  (5431058240, 2, 'EVERY', '12:10', '13:40', 'ОРЭ (лекция), Тюрин В. А.', '305', 1, 13, 'EVERY'),
  (5431058240, 2, 'EVERY', '13:50', '15:20', 'Физкультура', NULL, 1, 18, 'EVERY'),
  (5431058240, 2, 'EVERY', '15:50', '17:20', 'Сети и системы передачи информации (лекция), Рябченко Е. Ю.', '112', 1, 18, 'EVERY'),

  (5431058240, 3, 'EVERY', '08:30', '10:00', 'Экономика (практика), Вахитова Т. М.', '806', 1, 9, 'EVERY'),
  (5431058240, 3, 'EVERY', '10:10', '13:40', 'Мат. логика и теория алгоритмов (лабораторная), Панищев О. Ю.', '909', 1, 17, 'EVEN'),
  (5431058240, 3, 'EVERY', '13:50', '15:20', 'Теоретические основы компьютерной безопасности (лекция), Насыров И. А.', '110', 1, 17, 'EVERY'),
  (5431058240, 3, 'EVERY', '15:50', '17:20', 'Английский язык (практика, 2 группа), Хакимзянова А. С.', '504', 1, 17, 'EVERY'),

  (5431058240, 4, 'EVERY', '12:10', '15:20', 'Теоретические основы компьютерной безопасности (лабораторная), Насыров И. А.', '120', 5, 11, 'EVERY'),
  (5431058240, 4, 'EVERY', '15:50', '17:20', 'Мат. логика и теория алгоритмов (лекция), Панищев О. Ю.', '906', 1, 17, 'EVERY'),

  (5431058240, 5, 'EVERY', '10:10', '11:40', 'Цифровая обработка сигналов (лекция), Ишмуратов Р. А.', '808', 1, 15, 'ODD'),
  (5431058240, 5, 'EVERY', '12:10', '13:40', 'ОРЭ (лекция), Тюрин В. А.', '305', 1, 12, 'EVERY'),
  (5431058240, 5, 'EVERY', '13:50', '15:20', 'Физкультура', NULL, 1, 18, 'EVERY'),

  (5431058240, 6, 'EVERY', '08:30', '10:00', 'Теория информации (лекция), Шемахин А. Ю.', '110', 1, 18, 'EVERY'),
  (5431058240, 6, 'EVERY', '10:10', '13:40', 'Цифровая обработка сигналов (лабораторная), Ишмуратов Р. А.', '1107', 1, 18, 'EVEN'),
  (5431058240, 6, 'EVERY', '13:50', '17:20', 'Теория информации (лабораторная), Епюнешников А. В.', '1203', 1, 10, 'ODD');
