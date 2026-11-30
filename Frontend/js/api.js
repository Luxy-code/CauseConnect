
const API_BASE = window.CAUSECONNECT_API_BASE || 'http://localhost:8080/api';

const API = {
    async request(endpoint, options = {}) {
    const url = `${API_BASE}${endpoint}`;
    const session = Auth.getSession();

    const headers = {
    'Content-Type': 'application/json',
    ...(options.headers || {}),
    ...(session && session.token
        ? { 'Authorization': `Bearer ${session.token}` }
        : {})
      };

        try {
            const response = await fetch(url, {
                ...options,
                headers
            });

            const contentType = response.headers.get('content-type') || '';
            let data = null;

            if (contentType.includes('application/json')) {
                data = await response.json();
            } else {
                const responseText = await response.text();

                try {
                    data = JSON.parse(responseText);
                } catch (_) {
                    data = responseText;
                }
            }

            if (!response.ok) {
                const errorMessage = data && data.error
                    ? data.error
                    : `HTTP error ${response.status}`;

                throw new Error(errorMessage);
            }

            return data;
        } catch (error) {
            console.error(
                `API Error on ${options.method || 'GET'} ${endpoint}:`,
                error
            );

            throw error;
        }
    },

    async getCampaigns(params = {}) {
        const searchParams = new URLSearchParams();

        if (params.status && params.status !== 'All') {
            searchParams.set('status', params.status);
        }

        if (params.creator_id) {
            searchParams.set('creator_id', params.creator_id);
        }

        const query = searchParams.toString();
        const endpoint = query ? `/campaigns?${query}` : '/campaigns';

        try {
            let list = await this.request(endpoint, {
                method: 'GET'
            });

            if (!Array.isArray(list)) {
                list = [];
            }

            if (params.category && params.category !== 'All') {
                list = list.filter(
                    campaign =>
                        (campaign.category || '').toLowerCase() ===
                        params.category.toLowerCase()
                );
            }

            return list;
        } catch (error) {
            console.error('Failed to load campaigns from backend:', error);
            return [];
        }
    },

    async getCampaignById(id) {
        try {
            return await this.request(`/campaigns/${id}`, {
                method: 'GET'
            });
        } catch (error) {
            console.error(`Failed to load campaign ${id}:`, error);
            return null;
        }
    },

    async createCampaign(data) {
        return await this.request('/campaigns', {
            method: 'POST',
            body: JSON.stringify(data)
        });
    },

    async updateCampaign(id, data) {
        return await this.request(`/campaigns/${id}`, {
            method: 'PUT',
            body: JSON.stringify(data)
        });
    },

    async deleteCampaign(id) {
        return await this.request(`/campaigns/${id}`, {
            method: 'DELETE'
        });
    },

    async updateCampaignStatus(id, status) {
        return await this.request(`/campaigns/${id}/status`, {
            method: 'PUT',
            body: JSON.stringify({
                status: status.toUpperCase()
            })
        });
    },

    async getContributions(campaignId = null, userId = null) {
        let endpoint = '/contributions';
        const params = new URLSearchParams();

        if (campaignId) {
            params.set('campaign_id', campaignId);
        }

        if (userId) {
            params.set('user_id', userId);
        }

        const query = params.toString();

        if (query) {
            endpoint += `?${query}`;
        }

        try {
            const response = await this.request(endpoint, {
                method: 'GET'
            });

            return Array.isArray(response) ? response : [];
        } catch (error) {
            console.error('Failed to load contributions:', error);
            return [];
        }
    },

    async createContribution(data) {
        return await this.request('/contributions', {
            method: 'POST',
            body: JSON.stringify(data)
        });
    },

    async deleteContribution(id) {
        return await this.request(`/contributions/${id}`, {
            method: 'DELETE'
        });
    },

    async getUpdates(campaignId = null) {
        let endpoint = '/updates';

        if (campaignId) {
            endpoint += `?campaign_id=${campaignId}`;
        }

        try {
            const response = await this.request(endpoint, {
                method: 'GET'
            });

            return Array.isArray(response) ? response : [];
        } catch (error) {
            console.error('Failed to load campaign updates:', error);
            return [];
        }
    },

    async createUpdate(data) {
        return await this.request('/updates', {
            method: 'POST',
            body: JSON.stringify(data)
        });
    },

    async deleteUpdate(id) {
        return await this.request(`/updates/${id}`, {
            method: 'DELETE'
        });
    },

    async getUsers() {
        try {
            const response = await this.request('/users', {
                method: 'GET'
            });

            return Array.isArray(response) ? response : [];
        } catch (error) {
            console.error('Failed to load users:', error);
            return [];
        }
    },

    async getUserById(id) {
        try {
            return await this.request(`/users/${id}`, {
                method: 'GET'
            });
        } catch (error) {
            return null;
        }
    },

    async updateUser(id, data) {
        return await this.request(`/users/${id}`, {
            method: 'PUT',
            body: JSON.stringify(data)
        });
    },

    async deleteUser(id) {
        return await this.request(`/users/${id}`, {
            method: 'DELETE'
        });
    },

    /* Notification Endpoints */
    async getNotifications() {
        try {
            const res = await this.request('/notifications', {
                method: 'GET'
            });

            return Array.isArray(res) ? res : [];
        } catch (error) {
            console.error("Failed to load notifications:", error);
            return [];
        }
    },

    async markNotificationRead(id) {
        return await this.request(`/notifications/${id}/read`, {
            method: 'PUT'
        });
    },

    async markAllNotificationsRead() {
        return await this.request('/notifications/read-all', {
            method: 'PUT'
        });
    },

    /* Saved Causes Endpoints */
    async getSavedCauses() {
        try {
            const res = await this.request('/saved-causes', {
                method: 'GET'
            });

            return Array.isArray(res) ? res : [];
        } catch (error) {
            console.error('Failed to load saved causes:', error);
            return [];
        }
    },

    async saveCause(campaignId) {
        return await this.request(`/saved-causes/${campaignId}`, {
            method: 'POST'
        });
    },

    async removeSavedCause(campaignId) {
        return await this.request(`/saved-causes/${campaignId}`, {
            method: 'DELETE'
        });
    },

    async getStats() {
        try {
            return await this.request('/stats', {
                method: 'GET'
            });
        } catch (error) {
            console.error('Failed to load stats from backend:', error);

            return {
                totalRaised: 0,
                totalCampaigns: 0,
                activeCampaigns: 0,
                pendingCampaigns: 0,
                contributionsCount: 0,
                usersCount: 0
            };
        }
    }
};

async function getCampaignsByCreator(creatorId) {
    return await API.getCampaigns({
        creator_id: creatorId
    });
}

async function getContributionsByUser(userId) {
    return await API.getContributions(null, userId);
}
