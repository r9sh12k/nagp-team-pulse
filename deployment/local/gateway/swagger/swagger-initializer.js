// Swagger UI for the local stack: http://localhost:5173/swagger/
// "Try it out" calls the API on this origin with your browser session, so sign in to the app (http://localhost:5173)
// in the same browser first. Writes need the CSRF token: it is copied from the XSRF-TOKEN cookie automatically.
window.onload = function () {
	const specs = [
		['web-bff (sign-in, session)', 'web-bff'],
		['Identity', 'identity'],
		['Habit', 'habit'],
		['Event Tracking', 'event-tracking'],
		['Challenge', 'challenge'],
		['Insight', 'insight'],
		['Notification', 'notification']
	];
	const xsrf = () => {
		const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
		return m ? decodeURIComponent(m[1]) : null;
	};
	window.ui = SwaggerUIBundle({
		urls: specs.map(([name, file]) => ({ name, url: `specs/${file}.json` })),
		'urls.primaryName': 'Identity',
		dom_id: '#swagger-ui',
		deepLinking: true,
		persistAuthorization: true,
		displayRequestDuration: true,
		tryItOutEnabled: false,
		presets: [SwaggerUIBundle.presets.apis, SwaggerUIStandalonePreset],
		plugins: [SwaggerUIBundle.plugins.DownloadUrl],
		layout: 'StandaloneLayout',
		requestInterceptor: (req) => {
			req.credentials = 'same-origin';
			if (!/^(GET|HEAD|OPTIONS)$/i.test(req.method)) {
				const token = xsrf();
				if (token) req.headers['X-XSRF-TOKEN'] = token;
			}
			return req;
		}
	});
};
