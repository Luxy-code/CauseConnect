
const Auth = {
    SESSION_KEY: "cc_session",

    getSession() {
        const raw = localStorage.getItem(this.SESSION_KEY);
        return raw ? JSON.parse(raw) : null;
    },

    setSession(user) {
    const sessionData = {
        user_id: user.user_id,
        name: user.name,
        email: user.email,
        role: user.role,
        token: user.token
    };

    localStorage.setItem(this.SESSION_KEY, JSON.stringify(sessionData));
},

    clearSession() {
        localStorage.removeItem(this.SESSION_KEY);
    },

    isLoggedIn() {
        return !!this.getSession();
    },

    isAdmin() {
        const session = this.getSession();
        return session && session.role === "admin";
    },

    requireLogin(redirectUrl = "login.html") {
        const session = this.getSession();

        if (!session) {
            window.location.href = redirectUrl;
            return null;
        }

        return session;
    },

    requireAdmin(redirectUrl = "admin-login.html") {
        const session = this.getSession();

        if (!session || session.role !== "admin") {
            window.location.href = redirectUrl;
            return null;
        }

        return session;
    },

    async login(email, password) {
        try {
            const response = await fetch(`${API_BASE}/auth/login`, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json"
                },
                body: JSON.stringify({
                    email: email.trim(),
                    password
                })
            });

            const data = await response.json();

            if (response.ok && data) {
                this.setSession(data);
                return {
                    success: true,
                    user: data
                };
            }

            return {
                success: false,
                error: data.error || "Invalid email or password."
            };
        } catch (error) {
            return {
                success: false,
                error: "Cannot connect to backend server. Make sure the Java backend is running."
            };
        }
    },

    async register({ name, email, password, role = "contributor" }) {
        try {
            const response = await fetch(`${API_BASE}/auth/register`, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json"
                },
                body: JSON.stringify({
                    name: name.trim(),
                    email: email.trim(),
                    password,
                    role: role.toUpperCase()
                })
            });

            const data = await response.json();

            if (response.ok && data) {
                this.setSession(data);
                return {
                    success: true,
                    user: data
                };
            }

            return {
                success: false,
                error: data.error || "Registration failed."
            };
        } catch (error) {
            return {
                success: false,
                error: "Cannot connect to backend server. Make sure the Java backend is running."
            };
        }
    },

    async adminLogin(email, password) {
        const result = await this.login(email, password);

        if (result.success) {
            if ((result.user.role || "").toLowerCase() !== "admin") {
                this.clearSession();

                return {
                    success: false,
                    error: "Access denied. Administrator privileges required."
                };
            }

            return {
                success: true,
                user: result.user
            };
        }

        return result;
    },

    async updateProfile({ name, email, password }) {
        const session = this.getSession();

        if (!session) {
            return {
                success: false,
                error: "Not logged in"
            };
        }

        try {
            const payload = {};

            if (name) payload.name = name.trim();
            if (email) payload.email = email.trim();
            if (password) payload.password = password;

            const updated = await API.updateUser(session.user_id, payload);

            if (updated && !updated.error) {
                this.setSession(updated);

                return {
                    success: true,
                    user: updated
                };
            }

            return {
                success: false,
                error: updated && updated.error
                    ? updated.error
                    : "Failed to update profile"
            };
        } catch (error) {
            return {
                success: false,
                error: error.message || "Failed to update profile"
            };
        }
    }
};

function getSession() {
    return Auth.getSession();
}

function setSession(user) {
    Auth.setSession(user);
}

function clearSession() {
    Auth.clearSession();
}

function requireLogin() {
    return Auth.requireLogin();
}

function requireAdmin() {
    return Auth.requireAdmin();
}

function findUserByEmail(email) {
    const users = getUsers();

    return users.find(
        user => user.email.toLowerCase() === String(email).trim().toLowerCase()
    );
}

function initLoginPage() {
    const form = document.getElementById("login-form");

    if (!form) return;

    form.addEventListener("submit", async function (event) {
        event.preventDefault();

        const email = form.email.value.trim();
        const password = form.password.value;
        const errorBox = document.getElementById("login-error");

        if (errorBox) {
            errorBox.classList.add("hidden");
        }

        if (!email || !password) {
            if (errorBox) {
                errorBox.textContent = "Please enter both email and password.";
                errorBox.classList.remove("hidden");
            }

            return;
        }

        const result = await Auth.login(email, password);

        if (result.success) {
            if (result.user.role === "admin") {
                if (errorBox) {
                    errorBox.textContent = "Admin accounts should log in from the Admin Portal.";
                    errorBox.classList.remove("hidden");
                }

                return;
            }

            showToast(
                "Welcome back to CauseConnect, " +
                result.user.name.split(" ")[0] +
                "!"
            );

            setTimeout(() => {
                window.location.href =
                    result.user.role.toUpperCase() === "CONTRIBUTOR"
                        ? "contributor-dashboard.html"
                        : "creator-dashboard.html";
            }, 500);
        } else if (errorBox) {
            errorBox.textContent = result.error || "Invalid email or password.";
            errorBox.classList.remove("hidden");
        }
    });

    window.quickFillLogin = function (email, pass) {
        if (form.email) form.email.value = email;
        if (form.password) form.password.value = pass;

        showToast(`Filled credentials for ${email}`);
    };
}

function initRegisterPage() {
    const form = document.getElementById("register-form");

    if (!form) return;

    let selectedRole = "creator";

    const roleButtons = document.querySelectorAll(".role-toggle button");

    roleButtons.forEach(button => {
        button.addEventListener("click", () => {
            roleButtons.forEach(item => item.classList.remove("active"));
            button.classList.add("active");
            selectedRole = button.dataset.role || "creator";
        });
    });

    function fieldError(field, message) {
        const errorElement = form.querySelector(`[data-error-for="${field}"]`);
        const inputElement = form.elements[field];

        if (!errorElement) return;

        if (message) {
            errorElement.textContent = message;
            errorElement.classList.add("show");

            if (inputElement) {
                inputElement.classList.add("error");
            }
        } else {
            errorElement.classList.remove("show");

            if (inputElement) {
                inputElement.classList.remove("error");
            }
        }
    }

    form.addEventListener("submit", async function (event) {
        event.preventDefault();

        let valid = true;

        const name = form.name.value.trim();

        if (!name) {
            fieldError("name", "Full name is required.");
            valid = false;
        } else {
            fieldError("name", "");
        }

        const email = form.email.value.trim();

        if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
            fieldError("email", "Enter a valid email address.");
            valid = false;
        } else {
            fieldError("email", "");
        }

        const password = form.password.value;

        if (password.length < 6) {
            fieldError("password", "Password must be at least 6 characters.");
            valid = false;
        } else {
            fieldError("password", "");
        }

        if (form.confirm_password && form.confirm_password.value !== password) {
            fieldError("confirm_password", "Passwords do not match.");
            valid = false;
        } else if (form.confirm_password) {
            fieldError("confirm_password", "");
        }

        if (!valid) return;

        const result = await Auth.register({
            name,
            email,
            password,
            role: selectedRole
        });

        if (result.success) {
            showToast(
                "Account created! Welcome to CauseConnect, " +
                result.user.name.split(" ")[0] +
                "!"
            );

            setTimeout(() => {
                window.location.href =
                    selectedRole === "contributor"
                        ? "contributor-dashboard.html"
                        : "creator-dashboard.html";
            }, 500);
        } else {
            fieldError("email", result.error);
        }
    });
}

function initAdminLoginPage() {
    const form = document.getElementById("admin-login-form");

    if (!form) return;

    form.addEventListener("submit", async function (event) {
        event.preventDefault();

        const errorBox = document.getElementById("admin-login-error");

        if (errorBox) {
            errorBox.classList.add("hidden");
        }

        const email = form.email.value.trim();
        const password = form.password.value;

        const result = await Auth.adminLogin(email, password);

        if (result.success) {
            showToast("Welcome back, Administrator!");

            setTimeout(() => {
                window.location.href = "admin-dashboard.html";
            }, 500);
        } else if (errorBox) {
            errorBox.textContent = result.error ||
                "Invalid admin credentials. Try admin@causeconnect.com / admin123.";

            errorBox.classList.remove("hidden");
        }
    });
}

async function initProfilePage() {
    const session = Auth.requireLogin();

    if (!session) return;

    const nameElement = document.getElementById("profile-name");
    const emailElement = document.getElementById("profile-email");
    const avatarElement = document.getElementById("profile-avatar");
    const roleElement = document.getElementById("profile-role");

    if (nameElement) {
        nameElement.textContent = session.name;
    }

    if (emailElement) {
        emailElement.textContent = session.email;
    }

    if (avatarElement) {
        avatarElement.textContent = initials(session.name);
    }

    if (roleElement) {
        roleElement.textContent =
            (session.role || "").toLowerCase() === "admin"
                ? "Platform Administrator"
                : "Cause Changemaker / Contributor";
    }

    try {
        const myCampaigns = await API.getCampaigns({
            creator_id: session.user_id
        });

        const myContributions = await API.getContributions(
            null,
            session.user_id
        );

        const campaignCountElement = document.getElementById("profile-campaign-count");
        const contributionCountElement = document.getElementById("profile-contribution-count");
        const contributionTotalElement = document.getElementById("profile-contribution-total");

        if (campaignCountElement) {
            campaignCountElement.textContent = myCampaigns.length;
        }

        if (contributionCountElement) {
            contributionCountElement.textContent = myContributions.length;
        }

        if (contributionTotalElement) {
            const total = myContributions.reduce(
                (sum, contribution) => sum + Number(contribution.amount),
                0
            );

            contributionTotalElement.textContent = formatCurrency(total);
        }
    } catch (error) {
        console.warn("Could not load user profile counts:", error);
    }

    const form = document.getElementById("profile-form");

    if (form) {
        if (form.name) form.name.value = session.name;
        if (form.email) form.email.value = session.email;

        form.addEventListener("submit", async function (event) {
            event.preventDefault();

            const newName = form.name
                ? form.name.value.trim()
                : session.name;

            const newEmail = form.email
                ? form.email.value.trim()
                : session.email;

            const newPassword = form.password && form.password.value
                ? form.password.value
                : null;

            const result = await Auth.updateProfile({
                name: newName,
                email: newEmail,
                password: newPassword
            });

            if (result.success) {
                showToast("Profile updated successfully!");

                if (nameElement) {
                    nameElement.textContent = result.user.name;
                }

                if (emailElement) {
                    emailElement.textContent = result.user.email;
                }

                if (avatarElement) {
                    avatarElement.textContent = initials(result.user.name);
                }
            } else {
                showToast(result.error || "Failed to update profile", "danger");
            }
        });
    }

    const logoutButton = document.getElementById("profile-logout");

    if (logoutButton) {
        logoutButton.addEventListener("click", () => {
            Auth.clearSession();
            window.location.href = "index.html";
        });
    }
}

function initGoogleSignIn(role = "CONTRIBUTOR") {
    if (window.googleSignInInitialized) return;

    const button = document.getElementById("google-login-button");
    if (!button) return;

    // Wait until Google's sign-in library has loaded.
    if (!window.google || !google.accounts || !google.accounts.id) {
        setTimeout(() => initGoogleSignIn(role), 300);
        return;
    }

    window.googleSignInInitialized = true;

    google.accounts.id.initialize({
        client_id: "1069374843702-s0ru2l9len575an09fef6osbia17oih6.apps.googleusercontent.com",

        callback: async function (response) {
            const errorBox = document.getElementById("login-error");

            if (errorBox) errorBox.classList.add("hidden");

            try {
                const res = await fetch(`${API_BASE}/auth/google`, {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify({
                        credential: response.credential,
                        role: (window.selectedRegistrationRole || role).toUpperCase()
                    })
                });

                const data = await res.json();

                if (!res.ok) {
                    if (errorBox) {
                        errorBox.textContent = data.error || "Google sign-in failed.";
                        errorBox.classList.remove("hidden");
                    }
                    return;
                }

                Auth.setSession(data);

                showToast("Welcome to CauseConnect, " + data.name.split(" ")[0] + "!");

                const userRole = data.role.toLowerCase();

                setTimeout(() => {
                    if (userRole === "admin") {
                        window.location.href = "admin-login.html";
                    } else if (userRole === "contributor") {
                        window.location.href = "contributor-dashboard.html";
                    } else {
                        window.location.href = "creator-dashboard.html";
                    }
                }, 500);

            } catch (error) {
                if (errorBox) {
                    errorBox.textContent = "Cannot connect to backend server.";
                    errorBox.classList.remove("hidden");
                }
            }
        }
    });

    google.accounts.id.renderButton(button, {
        theme: "outline",
        size: "large",
        shape: "rectangular",
        text: "continue_with",
        width: 280
    });
}
