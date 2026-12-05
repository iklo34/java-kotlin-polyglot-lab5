/**
 * Низькорівневий Java-шар: моделі даних (records) і репозиторій логів.
 *
 * <p>{@link org.jspecify.annotations.NullMarked}: усі типи в пакеті за замовчуванням
 * не допускають {@code null}. Значення, що можуть бути {@code null}, явно позначені
 * {@link org.jspecify.annotations.Nullable}. Kotlin читає цю розмітку і бачить
 * {@code String} та {@code String?} замість платформного типу {@code String!}.
 */
@NullMarked
package ua.kpi.comsys.polyglot.java;

import org.jspecify.annotations.NullMarked;
