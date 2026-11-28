'use strict';

(() => {
    const applicationControls = document.getElementById('application-controls');
    if (applicationControls?.dataset.serverRendered !== 'true') return;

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

    let jobsTimer;
    const activeStates = new Set(['PENDING', 'RUNNING', 'RETRY_WAIT']);

    function renderJobs(jobs) {
        const list = document.getElementById('sync-jobs');
        list.replaceChildren();
        for (const job of jobs) {
            const item = document.createElement('li');
            item.append(document.createTextNode(`${job.username}: ${job.status} (attempt ${job.attempts}/3)`));
            if (job.status === 'SUCCEEDED') {
                item.append(document.createTextNode(` — imported ${job.importedGames}, stored ${job.totalStoredGames}`));
            }
            if (job.lastError) item.append(document.createTextNode(` — ${job.lastError}`));
            if (job.status === 'RETRY_WAIT') {
                item.append(document.createTextNode(` — retry ${localDateTime.format(new Date(job.nextAttemptAt))}`));
            }
            if (activeStates.has(job.status)) {
                const cancel = document.createElement('button');
                cancel.type = 'button';
                cancel.className = 'btn btn-sm btn-outline-secondary ms-2';
                cancel.textContent = 'Cancel';
                cancel.addEventListener('click', async () => {
                    cancel.disabled = true;
                    try {
                        const response = await fetch('/api/me/sync-jobs/' + encodeURIComponent(job.id), {
                            method: 'DELETE', headers: { Authorization: 'Bearer ' + localStorage.getItem('token') }
                        });
                        if (!response.ok) throw new Error('Cancel request failed');
                        await loadJobs();
                    } catch {
                        message.textContent = 'Cannot cancel the job. Please try again.';
                        cancel.disabled = false;
                    }
                });
                item.append(cancel);
            }
            list.append(item);
        }
    }

    async function loadJobs() {
        clearTimeout(jobsTimer);
        if (!localStorage.getItem('token')) return;
        try {
            const response = await fetch('/api/me/sync-jobs', {
                headers: { Authorization: 'Bearer ' + localStorage.getItem('token') }
            });
            if (response.status === 401) {
                localStorage.removeItem('token');
                showSignInRequired();
                return;
            }
            if (!response.ok) throw new Error('Cannot load jobs');
            const jobs = await response.json();
            renderJobs(jobs);
            if (jobs.some(job => activeStates.has(job.status))) jobsTimer = setTimeout(loadJobs, 2000);
        } catch {
            message.textContent = 'Cannot load synchronization status. Retrying…';
            jobsTimer = setTimeout(loadJobs, 5000);
        }
    }

    loadProfile().then(loadJobs);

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
                if (form.hasAttribute('data-sync-form')) {
                    message.textContent = 'Synchronization queued. Its status is shown below.';
                    await loadJobs();
                } else {
                    window.location.reload();
                }
            } catch {
                message.textContent = 'Cannot connect to the server. Please try again.';
            } finally {
                button.disabled = !localStorage.getItem('token');
                refreshSyncButtons();
            }
        });
    }

    applicationControls.disabled = false;
})();
