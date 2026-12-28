UPDATE platform_settings SET value = '500000'
 WHERE key = 'ai.studio_source_max_chars' AND (value #>> '{}')::integer = 200000;
