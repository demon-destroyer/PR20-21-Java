CREATE DATABASE JdbcLabDb;
GO
USE JdbcLabDb;
GO

CREATE TABLE Accounts (
                          Id INT IDENTITY(1,1) PRIMARY KEY,
                          OwnerName NVARCHAR(100) NOT NULL,
                          Balance DECIMAL(18, 2) NOT NULL CHECK (Balance >= 0)
);
GO

INSERT INTO Accounts (OwnerName, Balance) VALUES
(N'Олександр', 1000.00),
(N'Марія', 500.00);
GO