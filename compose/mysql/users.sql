-- Runs once, when the warehouse volume is empty. The database itself comes from MYSQL_DATABASE.
-- The tool reads the warehouse and can do nothing else; only the mock data loader creates and fills task_runs.
CREATE USER 'replay-tool'@'%' IDENTIFIED BY 'replay-tool-secret';
GRANT SELECT ON warehouse.* TO 'replay-tool'@'%';

CREATE USER 'mock-data-loader'@'%' IDENTIFIED BY 'mock-data-loader-secret';
GRANT CREATE, SELECT, INSERT, DELETE ON warehouse.* TO 'mock-data-loader'@'%';
