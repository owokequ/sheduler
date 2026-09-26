-- Артём и Лиза теперь посещают субботнюю лабораторную по теории информации
-- на чётных неделях. Лекция утром остаётся на каждой неделе.
UPDATE lesson
SET parity = 'EVEN'
WHERE owner_user_id = 5431058240
  AND day_of_week = 6
  AND start_time = '13:50'
  AND end_time = '17:20'
  AND subject = 'Теория информации (лабораторная), Епюнешников А. В.'
  AND first_week = 1
  AND last_week = 10
  AND parity = 'ODD';
