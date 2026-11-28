-- Tasks belong to exactly one user. Every application query filters on owner_id.
--
-- ON DELETE CASCADE: a task is private to its owner and nobody else can reach it (there is no
-- sharing and no administrative access), so a task whose owner is gone is unreachable data.
-- Deleting an account therefore deletes its tasks in the same statement. RESTRICT would make
-- every account deletion fail while tasks exist; SET NULL is impossible with NOT NULL owner_id.
CREATE TABLE tasks (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_id   BIGINT       NOT NULL,
    title      VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_tasks_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_tasks_title_not_blank CHECK (btrim(title) <> '')
);

-- Serves "WHERE owner_id = ? ORDER BY id" (list) and the owner_id lookups that the foreign key
-- cascade performs when a user is deleted. Single-task lookups use the primary key.
CREATE INDEX ix_tasks_owner_id_id ON tasks (owner_id, id);
