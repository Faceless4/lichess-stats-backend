'use strict';

async function loadLogs() {
    const output = document.getElementById('log-output');
    const token = localStorage.getItem('token');
    if (!token) {
        output.textContent = 'Sign in with an administrator account to view logs.';
        return;
    }
    try {
        const response = await fetch('/api/admin/logs', {
            headers: { Authorization: 'Bearer ' + token },
            cache: 'no-store'
        });
        if (response.status === 401) {
            localStorage.removeItem('token');
            output.textContent = 'Your session has expired. Please sign in again.';
            return;
        }
        if (response.status === 403) {
            output.textContent = 'Only administrators can view logs.';
            return;
        }
        if (!response.ok) {
            output.textContent = 'Could not load application logs.';
            return;
        }
        output.textContent = (await response.json()).join('\n');
    } catch {
        output.textContent = 'Cannot connect to the server. Please try again.';
    }
}

loadLogs();
