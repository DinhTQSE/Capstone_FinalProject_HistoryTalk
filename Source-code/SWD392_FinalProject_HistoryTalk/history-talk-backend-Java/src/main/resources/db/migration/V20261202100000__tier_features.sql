-- Feature catalog and per-tier features.
-- feature: fixed catalog of features a tier can grant (codes mirror the FeatureCode enum).
-- tier_feature: which features each tier has; a system admin ticks them per tier.

-- 1. feature catalog.
CREATE TABLE IF NOT EXISTS historical_schema.feature (
    code          VARCHAR(30)  PRIMARY KEY,
    name          VARCHAR(100) NOT NULL,
    description   TEXT,
    display_order INT          NOT NULL DEFAULT 0
);

INSERT INTO historical_schema.feature (code, name, display_order) VALUES
    ('VIDEO',        'Xem video',    1),
    ('VISUAL_NOVEL', 'Visual novel', 2),
    ('CHAT',         'Chat',         3),
    ('EXAM',         'Vấn đáp',      4),
    ('VOICE',        'Giọng nói',    5),
    ('VIDEO_CALL',   'Video call',   6),
    ('QUIZ',         'Quiz',         7),
    ('MAP',          'Bản đồ',       8)
ON CONFLICT (code) DO NOTHING;

-- 2. tier_feature: features granted by a tier.
CREATE TABLE IF NOT EXISTS historical_schema.tier_feature (
    tier_id      UUID        NOT NULL,
    feature_code VARCHAR(30) NOT NULL,
    PRIMARY KEY (tier_id, feature_code),
    CONSTRAINT fk_tier_feature_tier FOREIGN KEY (tier_id)
        REFERENCES historical_schema.tier (tier_id),
    CONSTRAINT fk_tier_feature_feature FOREIGN KEY (feature_code)
        REFERENCES historical_schema.feature (code)
);

-- 3. Default features for live tiers, by tier code. Live tiers with any other code get none.
INSERT INTO historical_schema.tier_feature (tier_id, feature_code)
SELECT t.tier_id, d.feature_code
  FROM historical_schema.tier t
  JOIN (VALUES
        ('FREE', 'VIDEO'), ('FREE', 'CHAT'), ('FREE', 'QUIZ'), ('FREE', 'MAP'),
        ('PLUS', 'VIDEO'), ('PLUS', 'VISUAL_NOVEL'), ('PLUS', 'CHAT'),
        ('PLUS', 'VOICE'), ('PLUS', 'QUIZ'), ('PLUS', 'MAP'),
        ('PRO', 'VIDEO'), ('PRO', 'VISUAL_NOVEL'), ('PRO', 'CHAT'), ('PRO', 'EXAM'),
        ('PRO', 'VOICE'), ('PRO', 'VIDEO_CALL'), ('PRO', 'QUIZ'), ('PRO', 'MAP')
       ) AS d (tier_code, feature_code) ON d.tier_code = t.code
 WHERE t.deleted_at IS NULL
ON CONFLICT DO NOTHING;
