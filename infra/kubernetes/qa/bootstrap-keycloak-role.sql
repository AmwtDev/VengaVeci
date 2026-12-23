SELECT format(
    CASE
        WHEN EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'service_role')
            THEN 'ALTER ROLE %I WITH LOGIN PASSWORD %L'
        ELSE 'CREATE ROLE %I LOGIN PASSWORD %L'
    END,
    :'service_role',
    :'service_password'
) \gexec

-- PostgreSQL 16+ requires SET ROLE on the new owner, and the RDS master user is not a superuser.
SELECT format('GRANT %I TO CURRENT_USER', :'service_role') \gexec
SELECT format('GRANT CONNECT, CREATE ON DATABASE %I TO %I', current_database(), :'service_role') \gexec
SELECT format('ALTER SCHEMA public OWNER TO %I', :'service_role') \gexec
