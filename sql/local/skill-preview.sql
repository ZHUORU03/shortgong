-- 本地联调用。使用独立样例账号，保留已有分类和帖子。
START TRANSACTION;

INSERT IGNORE INTO ct_category (parent_id, name, sort)
VALUES (0, '视频剪辑', 110), (0, 'PPT 排版', 111);

INSERT IGNORE INTO ct_user (openid, nickname)
VALUES ('xdg_local_skill_fixture', '小短弓样例');

INSERT INTO ct_wanted (school_id, user_id, category_id, title, budget_min, budget_max, description, expire_time)
SELECT school.id, author.id, category.id, sample.title, sample.budget_min, sample.budget_max,
       sample.description, CURRENT_TIMESTAMP + INTERVAL 15 DAY
FROM (
    SELECT '视频剪辑' AS category_name, '找同学剪一条社团招新视频' AS title,
           50 AS budget_min, 80 AS budget_max, '本地样例。已有素材，想剪成 45 秒短片，周五前看初版。' AS description
    UNION ALL
    SELECT 'PPT 排版', '求帮忙排一套社团路演 PPT', 40, 60,
           '本地样例。已有十页内容，想统一标题、图表和页面布局。'
) AS sample
JOIN ct_category AS category ON category.name = sample.category_name AND category.parent_id = 0 AND category.status = 0
JOIN ct_user AS author ON author.openid = 'xdg_local_skill_fixture'
JOIN ct_school AS school ON school.name IN ('北京大学', '萍乡学院') AND school.status = 0
WHERE NOT EXISTS (
    SELECT 1 FROM ct_wanted AS existing
    WHERE existing.school_id = school.id AND existing.user_id = author.id AND existing.category_id = category.id
          AND existing.title = sample.title
);

COMMIT;
