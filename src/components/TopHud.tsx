import React from 'react';
import { ChevronLeft, Settings } from 'lucide-react';

interface TopHudProps {
  onBack: () => void;
  onOpenSettings: () => void;
}

export const TopHud: React.FC<TopHudProps> = ({ onBack, onOpenSettings }) => {
  return (
    <header
      className="pointer-events-none fixed top-0 inset-x-0 z-40 safe-x"
      style={{ paddingTop: 'max(10px, env(safe-area-inset-top))' }}
    >
      <div className="w-full h-[32px] px-2.5 sm:px-4 flex items-center justify-between">
        {/* Far Top-Left: Circular Golden-Bordered Back (<) Button */}
        <div className="pointer-events-auto flex items-center shrink-0">
          <button
            type="button"
            onClick={onBack}
            aria-label="Home"
            title="Home"
            className="dak-hud-circle w-[32px] h-[32px] rounded-full flex items-center justify-center text-[#F6D365] hover:brightness-115 transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-[#FFF0B8]"
          >
            <ChevronLeft className="w-4 h-4 -ml-0.5" />
          </button>
        </div>

        {/* Far Top-Right: Single Circular Golden-Bordered Settings (⚙) Button */}
        <div className="pointer-events-auto flex items-center shrink-0">
          <button
            type="button"
            onClick={onOpenSettings}
            aria-label="Settings"
            title="Settings"
            className="dak-hud-circle w-[32px] h-[32px] rounded-full flex items-center justify-center text-[#F6D365] hover:brightness-115 transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-[#FFF0B8]"
          >
            <Settings className="w-4 h-4" />
          </button>
        </div>
      </div>
    </header>
  );
};
