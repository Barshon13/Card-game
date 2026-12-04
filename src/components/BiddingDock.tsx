import React from 'react';
import { motion } from 'motion/react';

interface BiddingDockProps {
  playerName: string;
  highestBid: number | null;
  highestBidderName: string | null;
  isAutoSevenMandatory: boolean;
  onBid: (amount: number) => void;
  onPass: () => void;
}

const BID_VALUES = [7, 8, 9, 10, 11, 12, 13] as const;

export const BiddingDock: React.FC<BiddingDockProps> = ({
  highestBid,
  isAutoSevenMandatory,
  onBid,
  onPass,
}) => {
  const minLegalBid = highestBid === null ? 7 : highestBid + 1;

  return (
    <motion.div
      initial={{ opacity: 0, scale: 0.88 }}
      animate={{
        opacity: 1,
        scale: 1,
        transition: { type: 'spring', stiffness: 430, damping: 26, mass: 0.8 },
      }}
      exit={{
        opacity: 0,
        scale: 0.9,
        transition: { duration: 0.16, ease: 'easeOut' },
      }}
      className="pointer-events-auto w-[min(92vw,344px)] mx-auto will-change-[transform,opacity]"
      role="region"
      aria-label="Place Your Bid"
    >
      <div className="rounded-[16px] bg-gradient-to-b from-[#07291A]/97 to-[#03180F]/97 border-[1.5px] border-[#EAB308] shadow-[0_16px_38px_rgba(0,0,0,0.72),0_0_18px_rgba(234,179,8,0.22)] px-3 py-2.5 backdrop-blur-xs">
        {/* Header Row */}
        <div className="flex items-center justify-between gap-2 mb-2 text-[11px] sm:text-xs leading-tight">
          <span className="font-extrabold text-[#FACC15] truncate">
            Place Your Bid
          </span>
          <span className="text-[#CDE5D7] font-semibold tabular-nums whitespace-nowrap shrink-0 text-[10.5px] sm:text-[11px]">
            {isAutoSevenMandatory
              ? 'Auto-7'
              : highestBid !== null
                ? `Highest: ${highestBid}`
                : 'Min: 7'}
          </span>
        </div>

        {/* Compact Touch-Friendly 4x2 Grid: Row 1 (7-10) | Row 2 (11-13 + PASS) */}
        <div className="grid grid-cols-4 gap-1.5">
          {BID_VALUES.map((val) => {
            const isLegal = val >= minLegalBid;
            const isHighlightedAutoSeven = isAutoSevenMandatory && val === 7;
            return (
              <button
                key={val}
                type="button"
                disabled={!isLegal}
                onClick={() => onBid(val)}
                className={`relative h-[36px] sm:h-[38px] rounded-xl font-black text-sm tabular-nums transition-all duration-150 focus-visible:outline-2 focus-visible:outline-[#FEF08A] ${
                  isHighlightedAutoSeven
                    ? 'dak-gold-button text-[#241302] ring-2 ring-[#FEF08A] shadow-[0_0_16px_rgba(250,204,21,0.78)] active:scale-95 hover:brightness-105 cursor-pointer'
                    : isLegal
                      ? 'dak-gold-button text-[#241302] active:scale-95 hover:brightness-105 cursor-pointer'
                      : 'bg-[#082619] text-[#6A9480] border border-white/10 opacity-45 cursor-not-allowed'
                }`}
              >
                {val}
                {isHighlightedAutoSeven && (
                  <span className="absolute -top-1.5 -right-1 px-1 rounded-full bg-[#16A34A] text-[8px] font-extrabold text-white border border-white/70 leading-tight shadow">
                    AUTO
                  </span>
                )}
              </button>
            );
          })}

          {/* Slot 8: Vibrant Crimson-Red PASS Button */}
          <button
            type="button"
            disabled={isAutoSevenMandatory}
            onClick={onPass}
            className={`h-[36px] sm:h-[38px] px-1 rounded-xl font-black text-xs tracking-wide transition-all duration-150 whitespace-nowrap focus-visible:outline-2 focus-visible:outline-[#FDA4AF] ${
              isAutoSevenMandatory
                ? 'bg-[#2A1419] text-[#9E7780] border border-white/10 opacity-45 cursor-not-allowed'
                : 'dak-pass-button text-white active:scale-95 hover:brightness-110 cursor-pointer'
            }`}
          >
            PASS
          </button>
        </div>
      </div>
    </motion.div>
  );
};
