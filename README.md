# CauseConnect 💙

**A simple, honest crowdfunding platform where people can start a cause, support a cause, or keep the whole process in check.**

Built for **PS No. 15 – Online Crowdfunding Platform** as part of the Java Programming project evaluation (GUVI × HCL × Galgotias University).

---

## So, what is this?

Imagine a teacher who wants to raise money for books for children who can't afford them. She needs a place to post that goal. A neighbour wants to contribute ₹500. And someone has to make sure the campaign is genuine before contributions are accepted.

That's CauseConnect. It's a web application with three types of users:

| Who | What they can do |
|---|---|
| **Creator** | Start campaigns, track funds raised, and post updates for supporters |
| **Contributor** | Browse campaigns, contribute, save causes, and view contribution history |
| **Admin** | Review campaigns, approve or reject them, and manage users and contributions |

One important rule: **contributors can only contribute to campaigns approved by an admin.** Contributions to rejected campaigns are blocked.

---

## How it's put together

We wanted to keep the technology simple and understandable, so we avoided unnecessary frameworks.

```text
Browser (HTML / CSS / JavaScript)
        │
        │ HTTP + JSON
        ▼
Java Backend (built-in HttpServer)
        │
        ▼
DAO Layer
(UserDAO, CampaignDAO, ContributionDAO, etc.)
        │
        ▼
JDBC
        │
        ▼
MySQL Database
(users, campaigns, contributions, campaign_updates, saved_causes)
```

We initially considered using Servlets/JSP. However, we chose Java's lightweight built-in `HttpServer` and Gson to exchange JSON data between the frontend and backend. This kept the project easier to understand and maintain.

### Technologies used

- **Java** – Object-oriented programming, collections, and backend logic
- **JDBC** – Database connectivity using PreparedStatement and transactions
- **MySQL** – Relational database
- **Gson** – JSON handling
- **HTML** – Page structure
- **CSS** – Styling and responsive layouts
- **JavaScript** – Frontend functionality and API communication

---

## What's inside the folder?

```text
causeconnect/
├── Backend/
│   ├── lib/                 # Required Java libraries and JAR files
│   ├── src/
│   │   ├── model/           # User, Campaign, Contribution, CampaignUpdate
│   │   ├── dao/             # Database operations
│   │   ├── database/        # Database connection
│   │   ├── service/         # Application service logic
│   │   └── server/          # HTTP server and API routes
│   └── out/                 # Compiled Java classes (generated)
│
└── Frontend/
    ├── *.html               # Login, registration, dashboards and other pages
    ├── css/                 # Stylesheets
    ├── js/                  # API, authentication and application logic
    ├── assets/images/       # Images and logo
    └── CROWDFUNDING.sql     # Database creation script
```

---

## Want to run it? Here's how

### 1. Requirements

- **JDK 11 or newer**
- **MySQL Server**
- MySQL Workbench or another MySQL client
- PowerShell or another terminal

The commands below are written for Windows PowerShell.

### 2. Set up the database

1. Open MySQL Workbench.
2. Open the SQL script at `Frontend/CROWDFUNDING.sql`.
3. Execute the script to create the database tables and demonstration data.

The application uses a database named `crowdfunding`.

### 3. Configure the database connection

The default connection settings in the project are:

- URL: `jdbc:mysql://localhost:3306/crowdfunding`
- Username: `root`
- Password: `root`

If your MySQL credentials are different, configure the environment variables before starting the backend:

```powershell
$env:DB_URL = "jdbc:mysql://localhost:3306/crowdfunding"
$env:DB_USER = "root"
$env:DB_PASSWORD = "your_mysql_password"
```

Use your own MySQL password. Never commit actual database credentials to GitHub.

### 4. Compile the Java backend

Open PowerShell in the main `causeconnect` project folder.

Run:

```powershell
javac -cp "Backend/lib/*" -d Backend/out (Get-ChildItem -Recurse -Filter *.java Backend/src).FullName
```

This compiles the Java source files into the `Backend/out` directory.

### 5. Start the backend server

Still from the project root, run:

```powershell
java -cp "Backend/out;Backend/lib/*" server.CauseConnectServer
```

On Linux/macOS, use `:` instead of `;` between classpath entries.

Once the backend starts successfully, open the frontend using the configured local frontend address.

**Note:** The backend and frontend must be configured to communicate with each other through the correct API address.

---

## Try it out: demonstration accounts

The database script includes demonstration accounts for testing the different user roles.

| Role | Demonstration email |
|---|---|
| Creator | `alice@test.com` |
| Contributor | `bob@test.com` |
| Admin | `admin@test.com` |

These accounts are intended for local testing. Their passwords should be obtained from the local demonstration database setup rather than shared publicly.

### A simple walkthrough

1. Log in as **Alice** and create a campaign.
2. Log in as **Admin** and approve the campaign.
3. Log in as **Bob**, browse the approved campaign, and contribute.
4. Return to Alice's dashboard to check the updated amount.
5. Alice can post campaign updates for contributors.
6. Bob can save causes and view his contribution history.

---

## Main features

### Creator
- Register and log in.
- Create crowdfunding campaigns.
- View personal campaigns.
- Track contributions and amounts raised.
- Post campaign updates.

### Contributor
- Register and log in.
- Browse approved campaigns.
- Contribute to campaigns.
- View contribution history.
- Save causes for later.
- Receive notifications.

### Admin
- View campaigns.
- Approve or reject submitted campaigns.
- View users and contributions.
- Manage platform activity.

---

## The API, for the curious

The frontend communicates with the Java backend through HTTP API endpoints.

| Endpoint | Purpose |
|---|---|
| `/api/auth` | User authentication and registration |
| `/api/campaigns` | Campaign listing, creation and management |
| `/api/contributions` | Making and viewing contributions |
| `/api/updates` | Campaign updates |
| `/api/users` | User information and administration |
| `/api/stats` | Dashboard statistics |
| `/api/saved-causes` | Saving and managing causes |

---

## The database in a nutshell

The main database tables include:

- **users** – Stores user IDs, names, email addresses, password hashes and roles.
- **campaigns** – Stores campaign details, creator IDs, goals, raised amounts and approval status.
- **contributions** – Stores contribution records, campaign IDs, user IDs and amounts.
- **campaign_updates** – Stores updates posted by campaign creators.
- **saved_causes** – Stores campaigns saved by contributors.

When someone contributes, the application inserts the contribution and updates the campaign's `raised_amount` inside **one JDBC transaction**. If either operation fails, the transaction can be rolled back to prevent inconsistent totals.

---

## Password security

CauseConnect uses Java's built-in **PBKDF2WithHmacSHA256** algorithm for password hashing.

- Passwords are hashed before being stored in the database.
- A randomly generated salt is used for each password.
- The implementation uses 210,000 iterations.
- Password verification is performed when users log in.
- Existing plain-text passwords are upgraded to PBKDF2 hashes after a successful login.

The project uses Java's built-in security libraries, so no additional password-hashing dependency is required.

---

## How we built it

We developed the application step by step and tested each part before moving forward:

1. Started with a console-based application to understand the basic functionality and user roles.
2. Designed the MySQL database schema.
3. Connected Java to MySQL using JDBC.
4. Created DAO classes for database operations.
5. Implemented registration, login and role-based access.
6. Added campaign creation and admin approval.
7. Implemented contributions and campaign updates.
8. Developed the web frontend using HTML, CSS and JavaScript.
9. Connected the frontend to the Java backend through APIs.
10. Tested the application and its main features.

---

## Current limitations

CauseConnect is an academic project and is not intended to be a production-ready financial platform.

- **Sessions:** Sessions are stored in memory. Restarting the backend logs users out.
- **Payment gateway:** Contributions are recorded in the database, but actual money is not transferred.
- **Deployment:** The frontend and backend require separate deployment configurations.
- **Security hardening:** Additional production-level protections, such as rate limiting, session expiry and stricter deployment configuration, would be needed before real-world use.

---

## Future improvements

Some features that could be added in future versions include:

- Real payment gateway integration.
- Email notifications for campaign approvals and updates.
- Campaign images and categories.
- Improved search and filtering.
- Campaign deadlines.
- Additional security and session-management improvements.

---

**CauseConnect – Connecting people with causes that matter.** 💙