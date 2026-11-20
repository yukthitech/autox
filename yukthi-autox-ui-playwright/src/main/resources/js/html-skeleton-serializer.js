(frameContentMap) => {
	frameContentMap = frameContentMap || {};

	function serializeNode(node) {
		if (!node) return '';
		if (node.nodeType === Node.TEXT_NODE) {
			let text = node.textContent.trim();
			return text.length > 0 && text.length < 50 ? text : '';
		}
		if (node.nodeType !== Node.ELEMENT_NODE) return '';
		const tagName = node.tagName.toLowerCase();
		if (['script', 'style', 'noscript', 'path', 'svg', 'meta', 'link'].includes(tagName)) return '';

		let attrStr = '';
		const attrs = ['id', 'name', 'class', 'type', 'placeholder', 'aria-label', 'role', 'data-testid'];
		for (let attr of attrs) {
			if (node.hasAttribute(attr)) {
				let val = node.getAttribute(attr);
				if (val && val.length < 100) attrStr += ` ${attr}="${val}"`;
			}
		}

		let childrenHtml = '';

		// 1. Handle Shadow DOM if present
		if (node.shadowRoot) {
			for (let child of node.shadowRoot.childNodes) {
				childrenHtml += serializeNode(child);
			}
		}

		// 2. Handle Iframes: Inject pre-extracted subframe content using unique key matching
		if (tagName === 'iframe') {
			let frameKey = node.id || node.name || node.getAttribute('src');
			if (frameKey && frameContentMap[frameKey]) {
				childrenHtml = frameContentMap[frameKey];
			} else {
				childrenHtml = '<!-- Cross-origin or unmatched iframe content -->';
			}
		} else {
			// 3. Standard Child Nodes
			for (let child of node.childNodes) {
				childrenHtml += serializeNode(child);
			}
		}

		return `<${tagName}${attrStr}>${childrenHtml}</${tagName}>`;
	}

	return document.body ? serializeNode(document.body) : '';
}
