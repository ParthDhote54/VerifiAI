CREATE TABLE app_user (
    id uuid PRIMARY KEY,
    username varchar(80) NOT NULL UNIQUE,
    password_hash varchar(100),
    role varchar(12) NOT NULL CHECK (role IN ('CANDIDATE','ADMIN')),
    status varchar(12) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','DISABLED')),
    onboarding varchar(16) NOT NULL DEFAULT 'PROFILE' CHECK (onboarding IN ('PROFILE','PREFERENCES','COMPLETE')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (username ~ '^[a-z0-9][a-z0-9._-]{2,79}$'),
    CHECK (password_hash IS NOT NULL OR username IN ('candidate','candidate2','catalogue-admin'))
);

INSERT INTO app_user (id, username, role, onboarding) VALUES
    ('5696df6f-5353-4d71-9dc1-804c3a7e7936', 'candidate', 'CANDIDATE', 'COMPLETE'),
    ('2ee3ee7d-2668-409f-a04b-03fd37e22db0', 'candidate2', 'CANDIDATE', 'COMPLETE'),
    ('acca6269-f380-42c2-997f-5cb7e893d592', 'catalogue-admin', 'ADMIN', 'COMPLETE');

ALTER TABLE candidate ADD COLUMN headline varchar(140), ADD COLUMN education varchar(100), ADD COLUMN background varchar(1000);
