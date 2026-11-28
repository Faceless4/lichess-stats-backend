'use strict';

const localDateTime = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
for (const element of document.querySelectorAll('time[data-local-time]')) {
    const date = new Date(element.dateTime);
    if (element.dateTime && !Number.isNaN(date.getTime())) {
        element.textContent = localDateTime.format(date);
    }
}

const message = document.getElementById('request-message');
const forms = document.querySelectorAll('[data-player-form], [data-sync-form], [data-profile-form]');
const authMessage = document.getElementById('auth-message');
let profileUsername = null;

function refreshSyncButtons() {
    for (const form of document.querySelectorAll('[data-sync-form]')) {
        form.querySelector('button').disabled = !localStorage.getItem('token') ||
            form.dataset.username.toLowerCase() !== profileUsername?.toLowerCase();
    }
}

async function loadProfile() {
    refreshSyncButtons();
    if (!localStorage.getItem('token')) return;
    try {
        const response = await fetch('/api/me/lichess-profile', {
            headers: { Authorization: 'Bearer ' + localStorage.getItem('token') }
        });
        if (response.ok) {
            profileUsername = (await response.json()).username;
            document.getElementById('profile-username').value = profileUsername;
        } else if (response.status === 401) {
            localStorage.removeItem('token');
            showSignInRequired();
        } else if (response.status !== 404) {
            message.textContent = 'Cannot load your profile. Please try again.';
        }
    } catch {
        message.textContent = 'Cannot connect to the server. Please try again.';
    }
    refreshSyncButtons();
}

loadProfile();

function showSignInRequired() {
    authMessage.hidden = false;
    for (const form of forms) {
        form.querySelector('button[type="submit"]').disabled = true;
    }
}

if (!localStorage.getItem('token')) {
    showSignInRequired();
}

for (const form of forms) {
    form.addEventListener('submit', async event => {
        event.preventDefault();
        const token = localStorage.getItem('token');
        if (!token) {
            showSignInRequired();
            return;
        }
        const button = form.querySelector('button[type="submit"]');
        button.disabled = true;
        message.textContent = 'Saving…';
        try {
            const headers = { Authorization: 'Bearer ' + token };
            const options = { method: form.hasAttribute('data-profile-form') ? 'PUT' : 'POST', headers };
            if (form.hasAttribute('data-player-form') || form.hasAttribute('data-profile-form')) {
                headers['Content-Type'] = 'application/json';
                options.body = JSON.stringify({ username: new FormData(form).get('username') });
            }
            const response = await fetch(form.action, options);
            if (response.status === 401) {
                localStorage.removeItem('token');
                showSignInRequired();
                message.textContent = 'Your session has expired. Please sign in again.';
                return;
            }
            if (!response.ok) {
                const error = await response.json().catch(() => ({}));
                message.textContent = error.fieldErrors && Object.keys(error.fieldErrors).length
                    ? Object.values(error.fieldErrors).join(' ')
                    : error.message || 'The request failed. Please try again.';
                return;
            }
            window.location.reload();
        } catch {
            message.textContent = 'Cannot connect to the server. Please try again.';
        } finally {
            button.disabled = !localStorage.getItem('token');
            refreshSyncButtons();
        }
    });
}
