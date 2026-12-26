/**
 * Enterprise Knowledge Assistant — GSAP 3 Motion Layer
 * Enhances the main Spring Boot workspace with smooth entrances, view transitions,
 * modal physics, and live chat message / citation animations.
 */
document.addEventListener('DOMContentLoaded', () => {
  if (!window.gsap || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    return;
  }

  // 1. Initial Workspace Entrance (explicit fromTo -> opacity: 1, clearProps: 'all')
  gsap.fromTo('.sidebar > *',
    { x: -14, opacity: 0 },
    { x: 0, opacity: 1, duration: 0.4, stagger: 0.04, ease: 'power2.out', clearProps: 'all' }
  );

  gsap.fromTo('.topbar .pipeline-badge, .topbar .status-chip',
    { y: -10, opacity: 0 },
    { y: 0, opacity: 1, duration: 0.38, stagger: 0.05, delay: 0.08, ease: 'power2.out', clearProps: 'all' }
  );

  gsap.fromTo('#welcomeHero > *, #welcomeHero .prompt-chip',
    { y: 16, opacity: 0 },
    { y: 0, opacity: 1, duration: 0.45, stagger: 0.04, delay: 0.12, ease: 'power3.out', clearProps: 'all' }
  );

  // 2. Live Chat Message & Citation Entrance via MutationObserver
  const chatMessages = document.getElementById('chatMessages');
  if (chatMessages) {
    const observer = new MutationObserver(mutations => {
      for (const m of mutations) {
        m.addedNodes.forEach(node => {
          if (node.nodeType === 1) {
            gsap.fromTo(
              node,
              { y: 16, opacity: 0 },
              { y: 0, opacity: 1, duration: 0.38, ease: 'power2.out', clearProps: 'transform' }
            );
            const cites = node.querySelectorAll('.citation-card, .citation-item');
            if (cites.length) {
              gsap.fromTo(
                cites,
                { y: 10, opacity: 0 },
                { y: 0, opacity: 1, duration: 0.32, stagger: 0.05, delay: 0.1, ease: 'power2.out', clearProps: 'transform' }
              );
            }
          }
        });
      }
    });
    observer.observe(chatMessages, { childList: true });
  }

  // 3. Smooth View Switch (Chat <-> Admin Dashboard)
  const navAdmin = document.getElementById('navAdmin');
  if (navAdmin) {
    navAdmin.addEventListener('click', () => {
      requestAnimationFrame(() => {
        gsap.fromTo(
          '#viewAdmin .metric-card, #viewAdmin .card-panel',
          { y: 16, opacity: 0 },
          { y: 0, opacity: 1, duration: 0.42, stagger: 0.06, ease: 'power2.out', clearProps: 'transform' }
        );
      });
    });
  }

  // 4. Upload Modal Entrance Physics
  ['btnOpenUpload', 'btnUploadModal2'].forEach(id => {
    const btn = document.getElementById(id);
    if (btn) {
      btn.addEventListener('click', () => {
        requestAnimationFrame(() => {
          gsap.fromTo(
            '#uploadModal .modal-dialog',
            { y: 20, scale: 0.96, opacity: 0 },
            { y: 0, scale: 1, opacity: 1, duration: 0.3, ease: 'power3.out', clearProps: 'transform' }
          );
        });
      });
    }
  });
});
