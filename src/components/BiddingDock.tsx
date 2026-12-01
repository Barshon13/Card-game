import React from 'react';
import { motion } from 'motion/react';

interface BiddingDockProps {
  highestBid: number | null;
  onBid: (amount: number) => void;
  onPass: () => void;
}

const BID_VALUES = [7, 8, 9, 10, 11, 12, 13] as const;

export const BiddingDock: React.FC<BiddingDockProps> = ({ highestBid, onBid, onPass }) => {
  const minLegalBid = highestBid === null ? 7 : highestBid + 1;

  return (
    <motion.div
      initial={{ opacity: 0, y: 14 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 10 }}
      transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
      className="w-full max-w-lg mx-auto px-2.5"
      role="region"
      aria-label="ডাক নির্বাচন প্যানেল"
    >
      <div className="rounded-xl bg-[#051E13]/95 border border-[#D4AF37]/38 shadow-2xl px-2.5 py-2 sm:px-3.5 sm:py-2.5">
        <div className="flex items-center justify-between gap-2 mb-2 text-[11px] sm:text-xs">
          <span className="font-bold text-[#F3CE67]">আপনার ডাকের পালা</span>
          <span className="text-[#A8CCB9] tabular-nums">
            {highestBid === null ? 'সর্বনিম্ন ডাক: 7' : `বর্তমান সর্বোচ্চ: ${highestBid}`}
          </span>
        </div>

        <div className="grid grid-cols-4 sm:grid-cols-8 gap-1.5">
          {BID_VALUES.map((val) => {
            const isLegal = val >= minLegalBid;
            return (
              <button
                key={val}
                type="button"
                disabled={!isLegal}
                onClick={() => onBid(val)}
                className={`h-11 rounded-lg font-extrabold text-sm sm:text-base tabular-nums transition-all duration-150 focus-visible:outline-2 focus-visible:outline-[#F3CE67] ${
                  isLegal
                    ? 'dak-gold-button text-[#261604] hover:brightness-105 cursor-pointer'
                    : 'bg-[#0C2C1E]/60 text-[#537866] border border-white/6 cursor-not-allowed'
                }`}
              >
                {val}
              </button>
            );
          })}

          <button
            type="button"
            onClick={onPass}
            className="h-11 rounded-lg font-bold text-xs sm:text-sm bg-[#163A2A] hover:bg-[#1E4C38] active:scale-[0.98] text-[#E6EFEA] border border-[#56876F]/50 transition-all duration-150 cursor-pointer whitespace-nowrap focus-visible:outline-2 focus-visible:outline-[#F3CE67]"
          >
            পাস
          </button>
        </div>
      </div>
    </motion.div>
  );
};
